# Loadup Modules UPMS Core 架构

## 职责与边界

UPMS 领域模型、应用服务与默认持久化适配。`core` 是单个发布 JAR，内部保留 `domain`、`app` 和
`infrastructure` 包边界；迁移脚本和自动配置均随本模块发布。

- `domain`：纯 Java 领域模型、规则、Gateway 与领域服务，不依赖 Spring、ORM、client HTTP 或应用层。
- `app`：用例服务、事务、登录策略、MapStruct 与自动配置；依赖 client/domain，不扫描 `infrastructure`。
- `infrastructure`：JDBC 网关实现、DO、Converter、Flyway 脚本与持久化自动配置。

`GitHubOAuthProvider` 在 `app` 包内通过 Spring `RestClient` 调用 GitHub 的 token 和 userinfo 接口并解析响应，是已登记的传输适配例外。

## Maven 依赖边界

核心内部依赖只有 `loadup-modules-upms-client`。主要框架与外部坐标（非完整清单，不含测试与 provided scope）：

- `loadup-components-database`、`loadup-components-runtime`、`loadup-components-configcenter-api`
- `loadup-commons-error`、`loadup-commons-dto`、`loadup-commons-json`、`loadup-commons-log`、`loadup-commons-masking`、`loadup-commons-util`
- `org.springframework:spring-context`、`spring-jdbc`、`spring-tx`、`spring-web`
- `org.springframework.security:spring-security-core`、`spring-security-crypto`
- `org.springframework.boot:spring-boot-starter`、`spring-boot-autoconfigure`、`spring-boot-starter-flyway`
- `org.mapstruct:mapstruct`、`tools.jackson.core:jackson-databind`

## 实现入口

主要入口文件：

- [`UpmsPersistenceAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/infrastructure/autoconfigure/UpmsPersistenceAutoConfiguration.java)
- [`UpmsAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsAutoConfiguration.java)
- [`UpmsSecurityProperties`](src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java)
- [`DepartmentService`](src/main/java/io/github/loadup/modules/upms/app/service/DepartmentService.java)
- [`PasswordResetService`](src/main/java/io/github/loadup/modules/upms/app/service/PasswordResetService.java)
- [`PermissionService`](src/main/java/io/github/loadup/modules/upms/app/service/PermissionService.java)
- [`RoleService`](src/main/java/io/github/loadup/modules/upms/app/service/RoleService.java)
- [`UserService`](src/main/java/io/github/loadup/modules/upms/app/service/UserService.java)
- [`VerificationCodeService`](src/main/java/io/github/loadup/modules/upms/app/service/VerificationCodeService.java)
- [`AccessDecisionService`](src/main/java/io/github/loadup/modules/upms/domain/service/AccessDecisionService.java)
- [`UserPermissionService`](src/main/java/io/github/loadup/modules/upms/domain/service/UserPermissionService.java)

## 分层与调用路径

Web → App → Domain Gateway → Infrastructure；认证适配位于 web，连接 UPMS 凭证校验与通用 AuthServer。

```text
Client Service / Web Controller → 应用服务编排 → 领域服务 / Gateway → 基础设施实现
```

## 部门树和负责人

建部门时锁住父节点后计算层级。移动通过 `DepartmentGateway.move` 按 ID 顺序锁定源节点和目标父节点，再逐层锁定子树。每批最多传入 500 个父节点或更新 500 个子节点。发现目标在子树内或重复经过同一节点时抛出业务异常，整笔移动回滚。读取树时按父 ID 建立索引并迭代遍历，顶级兼容旧数据的 `NULL` 和 `"0"`，写入统一用 `"0"`。树装配由应用层负责，已移除未使用的 `DepartmentGateway.buildTree`。

普通资料更新不写父节点和层级。负责人指派、用户转部门及删除用户都先锁用户，再写或锁部门。删除按 `leader_user_id` 索引清空关联并更新审计时间。自定义 Gateway 应遵守相同的事务和锁定顺序。

## 用户分页与关联装配

`UserService.getUserById(IdQuery)` 和 `getUserById(String)` 都在公开入口开启独立的只读 `REPEATABLE_READ` 事务。用户资料、直接角色和部门名称来自同一个快照。创建和更新用户时直接在写事务内装配返回值，保留本次写入的资料和角色变化。

`UserService.queryUsers` 在独立的只读可重复读事务内执行计数、分页和关联查询。外层未提交的写入在本次查询中不可见。单页内数据一致，跨请求翻页期间发生的增删仍可能影响 OFFSET 的位置。

自定义 `UserGateway` 使用 `search(PageQuery, Filter)` 替代原分页重载。计数和记录共享筛选谓词，默认 JDBC 查询通过 `POSITION` 匹配字面子串，列表不读取密码散列。排序字段从枚举映射为固定 SQL。

空页只计数。非空页通过 `RoleGateway.findRoleIdsByUserIds` 获取直接关系，再以 `RoleGateway.findByIds` 和 `DepartmentGateway.findNamesByIds` 批量读取去重后的角色和部门。每批最多 256 个 ID，保留用户分页顺序和停用角色，不展开继承权限。

## 用户角色并发控制

权限变更在同一事务内执行。自定义 `PermissionGateway.lockForUpdate` 需按 ID 顺序锁定当前权限与移动目标，新增和更新时用锁定读取沿父链检查缺失与环路。删除先锁目标，再锁定查询任一直接子节点，即使 MySQL 已建立可重复读快照也不能用旧快照判断是否允许删除。确认无子节点后清理角色关联，校验权限删除行数。

权限树按父 ID 分组后从根迭代挂载，分组和挂载耗时、辅助空间均为 O(n)，另有各层兄弟节点排序成本。完整树检查未挂载分支，用户菜单允许按可见性及授权过滤后只保留可达节点。同级按排序值和权限编码排列。

角色列表和树在只读可重复读事务内装配。自定义 `RoleGateway` 以 `search(PageQuery, Filter)` 替代旧的分页 `findAll(PageQuery)`，计数与分页共用条件。字段从枚举映射到固定 SQL 列，方向只取 ASC 或 DESC。树按排序值和 ID 读取全部角色。上级名称优先复用当前结果，缺失的通过 `findNamesByIds` 补齐。

`findPermissionIdsByRoleIds` 和 `findDepartmentIdsByRoleIds` 分别按角色分组读取关联。权限 ID 在整个结果中去重，经 `PermissionGateway.findSummariesByIds` 仅读取 ID、名称、编码和类型。每批最多 256 个 ID，不跨表 JOIN。默认实现非空列表执行计数、分页、两次关联查询，另有至多一次上级补查及每批一次权限摘要查询。空页只计数。整棵树读取一次角色，每批角色两次关联查询，每批去重权限一次摘要查询。

角色编辑在同一事务内按 ID 顺序锁定角色与移动目标。创建和移动时沿父链加锁校验环路，移动后逐层锁定子角色，仅写层级和更新时间。自定义 `RoleGateway` 需实现 `lockForUpdate`、`updateProfile`、`lockPermissionIds` 和 `lockDepartmentIds`，锁持续到事务结束。直接权限及自定义部门在角色锁内读取当前关联、比较预期集合，只对新增项检查启用状态并锁定目标，保留项沿用原关联 ID。

用户编辑、独立授权、撤销和删除以用户行锁串行化。自定义 `RoleGateway.replaceUserRoles` 必须在锁内读取当前直接角色，核对预期集合后只写差量。列表和详情通过 `User.isActive()` 输出 `canAssignRoles`，通过同一组锁定与过期标记计算 `canAssignRolesWhenEnabled`。用户编辑先更新启停状态，再处理角色差量。仅新增时在用户锁内重新检查启用、未锁定、账号和凭据均未过期，并按 ID 排序对新增角色取得共享锁，直到事务结束。角色删除先锁角色并检查子角色与成员。用户删除由 `UserGateway.deleteById` 在用户锁内清理关联。用户和角色引用部门时都使用共享锁，避免两个入口互相等待部门和角色的排他锁。

## 登录历史分页

`LoginLogGatewayImpl` 的五个分页方法各自开启只读 `REQUIRES_NEW` 事务，隔离级别为 `REPEATABLE_READ`。总数和当页记录共享快照，超过末页仍返回实际总数。独立请求之间的新增或清理可能使偏移量分页的位置变化。登录日志统一按 `login_time DESC, id DESC` 排序。

个人历史查询使用 `user_id` 等值过滤。PostgreSQL 和 MySQL 的初始脚本以 `idx_login_user_time_id (user_id, login_time DESC, id DESC)` 替换原用户单列索引，保留按时间清理和按状态筛选的独立索引。已有库升级时需评审索引替换与 Flyway 校验和。

## OAuth 首次开户

`OAuthLoginStrategy.authenticate` 挂起外层事务，完成提供方调用及绑定查询。独立 Spring Bean `OAuthRegistrationService` 在本地事务中读取注册策略，委托 `UserProvisioning` 校验资料、保存账号并写入初始角色，最后保存绑定。自定义用户、角色和绑定 Gateway 须加入同一事务，绑定须保证 `(provider, open_id)` 唯一。保存失败会回滚全部写入。重查未找到原绑定时拒绝登录。

外部身份必须非空且不超过 128 个字符，不截断 openId。可选昵称、头像和 unionId 为空或超出存储上限时忽略。验证结论仅用于新用户的对应联系方式，已有绑定登录不覆盖本地资料。

## 账号写入与锁定

用户资料、改密、登录成功、登录失败和管理员锁定操作各自更新对应列。登录写入与改密核对当前密码摘要及账号可用状态，过期快照无法覆盖已提交的改密或锁定。登录成功还核对联系方式，并清零失败次数。自定义 `UserGateway` 实现须遵循相同的条件更新和事务边界。

资料更新时，姓名、邮箱、手机号的 `null` 表示不修改，空字符串写入 SQL `NULL`。邮箱和手机号的验证标记由同一条 SQL 根据写入前的字段值分别判定，忽略调用方传入的验证标记。两种数据库均要求用户归属部门。

密码登录失败在独立事务中用一条条件更新递增计数，到达阈值时同时设置临时锁。临时锁使用 `status=2` 和 `account_non_locked=false`，到期时按原锁定时间条件解锁并重读账号。手动锁定保留启用或禁用状态，覆盖临时锁后不再自动到期。管理员解锁会清空锁定时间和计数，只把临时锁状态恢复为启用，保留禁用状态。

## 验证码存储

`VerificationCodeService` 通过领域端口 `VerificationCodeStore` 调用基础设施实现。默认由持久化自动配置注册 Caffeine 实现。
显式选择 Redis 时由 `UpmsRedisVerificationAutoConfiguration` 注册 Spring Data Redis 实现，Redis 依赖由宿主选择。
两种实现都允许宿主替换存储 Bean。登录和重置的隔离、期限及失败处理见[上级架构](../ARCHITECTURE.md)。

## 装配规则

- [`UpmsPersistenceAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/infrastructure/autoconfigure/UpmsPersistenceAutoConfiguration.java)
  独立登记六类默认 Gateway（User、Role、Permission、Department、LoginLog、UserOAuthBinding），逐接口
  `ConditionalOnMissingBean`，并通过 `beforeName` 先于 `UpmsAutoConfiguration` 装配；Converter 由唯一的 converter 包扫描纳入，不新增 Mapper 扫描。
- [`UpmsAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsAutoConfiguration.java)
  仅扫描 `app` 包，注册 `PasswordEncoder`（Delegating 编码及无前缀 BCrypt 匹配回退）、`UserPermissionService` 和
  `AccessDecisionService`。应用服务按构造依赖正常装配，缺少必需端口会暴露装配错误，不以粗粒度条件静默禁用整个 UPMS。
- 默认适配需要既有 `JdbcClient`/`NamedParameterJdbcTemplate`、Converter、Mapper、Clock 与 `IdGenerator`；缺失时失败，不把部分缺失误判为禁用全部服务。

## 扩展契约

- [`LoginStrategy`](src/main/java/io/github/loadup/modules/upms/app/strategy/LoginStrategy.java)：由实现方或调用方按接口定义对接。
- [`OAuthProvider`](src/main/java/io/github/loadup/modules/upms/app/strategy/oauth/OAuthProvider.java)：由实现方或调用方按接口定义对接。
- [`DepartmentGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/DepartmentGateway.java)、[`LoginLogGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/LoginLogGateway.java)、[`PermissionGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/PermissionGateway.java)、[`RoleGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/RoleGateway.java)、[`UserGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/UserGateway.java)、[`UserOAuthBindingGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/UserOAuthBindingGateway.java)：
  由实现方或调用方按接口定义对接。

## 配置归属

- [`UpmsSecurityProperties`](src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java)
  绑定 `loadup.modules.upms.security`。

## 可靠敏感访问

`UserSensitiveReadService` 不依赖具体审计实现，通过 `ObjectProvider<SensitiveReadAudit>` 支持普通 UPMS 无审计部署；明文操作必须有
recorder。顺序为参数校验 → 租户范围内目标查询 → 最新角色及资源数据范围判定 → 可靠审计 → MapStruct
输出映射。任一步失败不返回原值。禁止超级管理员短路或根据请求参数关闭审计。

## 授权批量读取

`UserPermissionService` 只在单次请求内保存角色索引。直接角色查询一次，按层加载未访问的上级，停用、缺失或重复节点截断。内存遍历保留直接角色及其祖先的原判定顺序。每批最多 256 个不同 ID，查询次数随继承深度及分片数变化。

- `LoginAuthorizationService` 重新核对账号状态。仅启用的直接角色产生角色码，父角色只贡献启用权限。权限详情按去重后的 ID 批量读取。
- 菜单按授权 ID 与启用且可见的菜单取交集，允许补齐无路径容器。未授权页面不能作为容器补入。
- 资源判定按精确权限码查找启用权限，分批筛选直接授予该权限的角色。仅为匹配角色批量读取自定义部门，并按授予角色分别判断。一次判定最多遍历一次相同的部门路径。
- `SensitiveSubjectReader` 通过独立 Spring Bean 建立快照边界，审计不占用该快照连接。

## 权限与数据边界

- **domain**：`UserPermissionService` 计算有效角色及其继承权限；`AccessDecisionService` 先核对角色授权，再按授予角色的
  `DataScope` 检查资源所属人或部门。继承的权限使用授予该权限的角色的数据范围，循环角色链按已访问 ID 截断。
- **infrastructure**：`upms_user_role`、`upms_role_permission`、`upms_role_department` 是关系存储，通过 Spring JDBC
  访问；仓储实现不承载授权决策。
- **app**：`AccessCheckService` 将 client 请求映射为领域资源属性。登录凭证、登录方式和 OAuth 提供商模型属于应用内部策略，不暴露在
  client。Web 适配不公开可代填任意 userId 的判定端点，调用方须从可信身份上下文获取 userId。

## 测试与数据生命周期

测试源码位于本模块 `src/test`。数据库集成测试使用 Testify 和 Testcontainers；`TestApplication` 只开启 Boot 自动配置，由正式自动配置负责装配顺序与条件判断，真实数据库不会替换为 Mock。

本地与 CI 共用 `application.yml` 的 SQL 初始化：先重置 UPMS 测试表及 Sequence 分配元数据，再执行 UPMS 初始迁移和 Database 提供的
`db/sequence/pg/schema.sql`。测试容器数据可清理；这些初始化脚本不得用于生产数据库。

测试使用 Database 的正式 ID 与事务装配。`UserServiceIT` 通过 `@TestifyTest` 注入 `FixtureSession`，再由 `given` 执行
`DepartmentUserFixture` 定义的计划。`UpmsAutoConfigurationTest`（过滤持久化/JDBC/ORM 类，验证自定义 Gateway 独立装配与原密码匹配）和
`UpmsPersistenceAutoConfigurationTest`（六类默认及逐项替换）仅验证 Bean 图，不替代真实数据库测试。架构测试
`ModuleBoundariesTest` 覆盖同一类路径上的 client、domain、app、infrastructure 与 web 包边界。

集成方式与配置示例见 [README.md](README.md)。
