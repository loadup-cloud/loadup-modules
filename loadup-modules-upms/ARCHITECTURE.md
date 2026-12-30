# UPMS 架构

账号安全自助读写由 `AccountSecurityController → AccountSecurityService → UserGateway/LoginLogGateway` 完成。密码修改复用
`UserService.changePassword` 的旧密码校验、编码与持久化；登录记录通过既有 `LoginLogGateway` 按本人 ID 分页读取。HTTP 层只从已验证
JWT 的 `LoadUpUser.userId` 取当前用户，不从请求读取用户 ID。`UpmsTokenController` 将服务端远端 IP
传入认证服务，成功及已知用户名的失败尝试写入登录日志。临时锁定到期后允许在认证时解锁；管理员手动锁定必须手动解除。

自助注册由 `AuthenticationService.register` 检查宿主策略及请求，使用服务端部门和可选角色构造 `UserCreateCommand`，在同一事务内调用 `UserFacade.createUser`。默认 JDBC 实现在插入前锁定启用部门，新增授权时锁定并复核角色。角色分配失败会回滚用户写入。管理员创建用户独立于注册开关。

OAuth 登录先在本地事务外换取令牌并读取提供方资料。若已有绑定，检查账号状态并记录登录。未绑定时，`OAuthRegistrationService` 在同一事务内创建用户、分配初始角色并写入绑定。两种注册入口共用 `RegistrationPolicy` 和 `UserProvisioning`。若并发注册触发唯一性冲突，当前事务回滚后仅按原提供方与 openId 重查绑定，再按已有账号处理。

## 授权快照

应用入口通过 `@AuthorizationSnapshot` 开启独立的 `REPEATABLE_READ` 只读事务。角色、权限、部门和用户来自同一事务数据源。直接调用领域服务不会自动开启快照。单次判定可以看到并发提交前或提交后的完整规则，后一次判定重新取快照。

登录凭证校验及登录记录在授权读取之前完成。敏感资料读取先在快照中加载目标用户和执行者并完成判定，结束快照后独立提交审计，最后转换已授权的目标对象。不会在审计后重新读取目标资料。

## 边界

```mermaid
flowchart LR
  Request[授权码登录] --> SAS[Spring Authorization Server]
  SAS --> Adapter[UPMS authserver 适配器（web）]
  Adapter --> UPMS[UPMS 凭证校验与 RBAC]
  SAS --> Token[访问令牌与刷新令牌]
  Token --> RS[Resource Server 验签]
  RS --> Controller[Controller 接口]
  Controller --> Method[方法级授权]
```

UPMS 的 `AuthenticationService.login` 选择登录策略、校验账号凭证并记录登录结果，返回 `AuthenticatedUserDTO`
，不签发令牌。用户、角色、权限、部门数据由 `upms-core` 内的 client/domain/infrastructure/app 分层管理。
`loadup-modules-upms-web` 内含可选适配器：`UpmsAuthenticationProvider` 使用 UPMS 登录接口，随后读取角色和权限；
`UpmsTokenController` 为前端提供 `/api/auth/login` JSON 接口并签发用户 JWT。

`loadup-components-oauth-server-core` 管理签名密钥和 JwtEncoder；启用 OAuth2 协议端点时也管理客户端、授权码和刷新令牌。JWT
的 `sub` 是 UPMS 用户 ID；`roles`、`permissions`、`username`、`aud` 与 `token_use` 在签发时写入。资源端由独立
`loadup-components-oauth-server-core` 校验。关闭协议端点时，资源端直接用本地公钥验签。

## 依赖方向

UPMS 领域对象、对外 DTO 和持久化对象的审计时间统一为 `createdAt`、`updatedAt`；数据库列为 `created_at`、`updated_at`，与框架
`BaseDO` 一致。

- UPMS `core` 依赖 commons/components，不依赖 SAS 实现；可选 `upms-web` 提供 Controller 与登录签发适配。
- `loadup-modules-upms-web` 依赖 UPMS core 与 `loadup-components-oauth-server-core`，包含实际安全协议装配，可按条件引入；不是只依赖
  AuthServer API。
- 资源服务器认证和业务授权作用于相应入口/用例；当前 HTTP 调用能力由 Framework 的 HTTP 组件提供，不再描述为尚未存在的未来组件。
- UpmsAutoConfiguration 仅扫描 `app`，保留原密码编码及领域权限服务；UpmsPersistenceAutoConfiguration 独立登记六类默认 Gateway，逐接口
  ConditionalOnMissingBean，并用 beforeName 明确先于 app。源码与回归源码位于 core，消费工程可逐接口替换 Gateway。
- `GitHubOAuthProvider` 在 app 内通过 Spring `RestClient` 调用 GitHub 的 token 和 userinfo 接口，是已登记的传输适配例外。
- `loadup-components-authorization` 提供 `@PreAuthorize` 方法安全和 `UserContext`，不注册 HTTP 放行链。

## RBAC 与 ABAC

- **client**：`AccessCheckCommand` 和 `AccessDecisionDTO` 是跨模块契约；用户详情只保留 client 的 `UserDetailDTO`
  ，角色/用户查询条件位于 client.query。
- **domain**：`UserPermissionService` 计算有效角色及其继承权限；`AccessDecisionService` 先核对角色授权，再按授予角色的
  `DataScope` 检查资源所属人或部门。继承的权限使用授予该权限的角色的数据范围，循环角色链按已访问 ID 截断。
- **infrastructure**：`upms_user_role`、`upms_role_permission`、`upms_role_department` 是关系存储，通过 Spring JDBC
  访问；仓储实现不承载授权决策。
- **app**：`AccessCheckService` 将 client 请求映射为领域资源属性。登录凭证、登录方式和 OAuth 提供商模型属于应用内部策略，不暴露在
  client。Web 适配不公开可代填任意 userId 的判定端点，调用方须从可信身份上下文获取 userId。

数据范围编码：`1` 全部、`2` 自定义部门、`3` 本部门、`4` 本部门及下级、`5`
仅本人。范围判定所需的所属人或部门属性缺失、未知范围、无有效权限或停用用户均拒绝；“全部”范围无需所属人和部门属性。多个有效角色采用“任一完整授权放行”。该
ABAC 切片只覆盖组织与所属人属性，没有通用表达式策略或环境属性规则；这些能力需具体用例再扩展。

## 运行约束

UPMS 应用密码编码器支持新写入的 `{bcrypt}` 和已有的 BCrypt 哈希。SAS 客户端密钥经 BCrypt 编码。生产环境需配置持久 RSA
私钥；不配置时的临时私钥仅适于本地开发。资源端应使用固定 issuer、audience 和可信 JWK，公开 API 路径由 `permit-all` 明确声明。

当前刷新令牌沿用授权时保存的用户主体，角色和权限是签发时快照；需要撤销后立即生效的部署，应缩短访问令牌有效期，并在上线前实现刷新阶段的
UPMS 重新校验及授权撤销存储。

## 敏感字段与明文访问边界

`upms-client` 输出 `UserDetailDTO` 声明 `@Masked`；domain/DO/Command 不声明展示规则。`upms-core` app 包的
`UserSensitiveReadService` 校验调用者和请求、读取租户范围内目标、执行 `AccessDecisionService`、调用 `SensitiveReadAudit`
，最后才经 Spring MapStruct `UserSensitiveConverter` 构造不带脱敏注解的 `UserSensitiveDTO`。

`upms-web` 的独立 Controller 从认证主体取得 actor，不接受客户端指定调用者；静态方法授权与 app 中最新角色/资源范围校验同时存在。purpose
为枚举，audit SPI 不接受任何敏感原文。审计模块是 web 的 optional 依赖，app/domain 无 audit 横向依赖；默认桥接仅在
AuditFacade 存在时装配，并以 REQUIRES_NEW 事务确保成功提交后才能返回。当前 web 的 Maven optional 依赖为
audit-client，自动配置通过 afterName 保持在 AuditAutoConfiguration 之后；app/domain 不直接依赖审计模块。缺少 recorder 时普通查询继续可用，明文请求失败。

普通输出不因角色权限变成明文；明文 DTO 的 toString 只输出 ID，且响应不可缓存。调用方仍须避免记录 HTTP body、DTO JSON
或敏感字段异常。首版未提供通用明文导出，导出处理器须显式执行展示脱敏。

## 公共边界与映射约束

Facade 是 client 的业务契约，应用服务直接实现；Controller 和跨模块消费者依赖 Facade。domain 保留业务状态、规则与
Gateway，表示层字段转换交给 Spring 管理的 MapStruct。共享配置固定 Spring 模式、构造器注入和目标字段严格校验。

写入方显式分配 ID。普通 Spring Data JDBC 聚合写入由框架自动审计维护审计时间，手写 SQL 显式维护 `created_at`/`updated_at`。业务表按部署 schema 隔离。需要保留历史时显式定义状态与读写条件，删除记录使用 `DELETE`。

所有数据对象的诊断文本使用 commons-json；诊断序列化与真实 API JSON 分离，避免因 HTTP 脱敏设置改变日志中的凭证披露规则。

## Client 入参与分页边界

client.command 表达业务写动作，client.query 表达只读条件；Controller 和 Facade 共用入参契约。模块专用 PageDTO 已移除，app
将领域分页对象映射为 commons-dto 的 PageDTO；Web 输出 PageResponse，避免分页结构随模块变化。领域 Gateway 的分页返回值不携带
HTTP envelope。

## 输入与安全约定

`PasswordPolicy` 定义各档规则和前端读取的约束数据。`PasswordPolicySettings` 订阅 ConfigCenter
配置并提供当前策略。创建、注册、修改和重置在编码或写入前使用当前策略。`@ValidPassword` 在请求绑定时检查 `normal` 的基础约束。

登录与重置共用 `VerificationCodeStore`，键区分用途、渠道和目标，重置额外绑定账号 ID。签发、计数、一次消费和按签发 ID 作废均为原子操作。
有效期 5 分钟，失败不续期。最多尝试 5 次，重置码使用或发送失败后仍保留本次签发的 60 秒重发限制。
本地实现使用有界 Caffeine 和定时过期清理。Redis 实现以服务端 TTL 计时，单键脚本完成状态转换，键和验证码使用带密钥的摘要。
同一部署的所有副本必须共享后端和密钥。

重置邮件和短信由宿主分别提供 `PasswordResetEmailSender` 和 `PasswordResetSmsSender`。投递失败仅作废相应签发记录，迟到的失败不能删除后续签发。
写入新密码时以条件更新重新核对账号状态、已验证的联系方式和原密码哈希。验证码消费独立于 JDBC 事务，密码写入失败后需重新申请验证码。

`PermissionService` 使用有效角色权限生成可见菜单树。它补齐启用且可见的无路径祖先分组，并按排序字段输出同级项。分组不会赋予页面权限。

查询默认 page=1、size=20，最多 100 条；用户排序字段为
createdAt、username、nickname、id，角色按已声明字段白名单排序。验证码不写日志，邮箱和手机号显式脱敏。业务时间和数据库审计字段使用
Spring 共享的 Clock，默认采用系统本地时区。

## 错误码契约

公开错误枚举位于 `io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum`，错误码以 `UPMS_` 开头。服务/领域/仓储使用
`CommonException(enum)`；系统原因可作为 cause 保留，响应文案仅来自枚举。WebMVC 统一返回 HTTP 200 的
result/data。枚举码按稳定公开契约维护，不用字符串消息覆盖。

## 分页契约

纯分页输入使用 `io.github.loadup.commons.dto.PageQuery`。HTTP 字段为 `page` 与 `size`，缺失或为 null 时分别取 1 与
20。显式非法值会被拒绝，每页上限为 100。业务查询保留自身筛选字段及平面分页字段，通过 `PageQuery.normalized`
复用规则并保留所属模块错误码。可变的 UPMS 查询在服务边界通过 `pagination()` 校验。各业务维护自己的排序白名单。

领域 Gateway 返回 `io.github.loadup.commons.domain.PageResult<T>`。应用层通过 Spring 注入的 MapStruct converter 和
`PageResult.map` 转换元素，使用 `PageDTO.of(result)` 保留数量、页码和每页长度。Facade 返回 `PageDTO`，Controller 返回
`PageResponse`。

分页 JSON 形如 `{result, data: [...], pageInfo: {totalCount, pageIndex, pageSize, ...}}`，`data` 为当前页数组。
`SuccessResponse` 用于普通成功响应。空 `PageDTO` 使用空数组与 0/1/20 作为元数据默认值。原有业务分页包装、
`DictionaryTypePageQuery`、`AccountLoginPageQuery` 或 `SuccessResponse.ofPage` 的 Java 调用方需切换到共享契约。HTTP URL
和载荷字段保持原有契约。

## 工件边界与实现

### loadup-modules-upms-client 实现

#### 密码重置边界

`PasswordResetFacade` 由 Core 实现。邮件和短信发送由宿主实现 `PasswordResetEmailSender`、`PasswordResetSmsSender`。
短信重置只通过 Java Facade 提供，发送器不负责验证码存储或密码写入。

- [`AccessCheckFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AccessCheckFacade.java)
- [`AuthenticationFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AuthenticationFacade.java)
- [`UserQueryFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/UserQueryFacade.java)

Web → App → Domain Gateway → Infrastructure；认证适配连接 UPMS 凭证校验与通用 AuthServer。

```text
业务调用 → AuthenticationService → SPI/领域契约 → 运行时实现
```

接口模块固定业务侧依赖方向；实现与默认基础设施位于 `loadup-modules-upms-core`。

#### 扩展契约

`UserPageQuery` 和 `RolePageQuery` 在构造时补齐页码 1、每页 20 条和各自排序默认值。构造器保留扁平 JSON 字段，分页合法性仍由校验注解与 `pagination()` 检查。密码和验证码仅用于输入。

- [`AccessCheckFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AccessCheckFacade.java)
  ：由实现方或调用方按接口定义对接。
- [`AuthenticationFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AuthenticationFacade.java)
  ：由实现方或调用方按接口定义对接。
- [`UserQueryFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/UserQueryFacade.java)：由实现方或调用方按接口定义对接。

#### 敏感输出契约

仅展示 DTO 依赖纯 Java `commons-masking` 注解，client 不依赖 WebMVC/Jackson 脱敏实现。查询入参、Command 与原值 DTO
不使用展示注解，避免入参或签名内容被修改。普通与明文输出类型分离，禁止通过权限动态切换同一 DTO 的 serializer。

### loadup-modules-upms-core 实现

- [`UpmsPersistenceAutoConfiguration`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/infrastructure/autoconfigure/UpmsPersistenceAutoConfiguration.java)
- [`UpmsAutoConfiguration`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsAutoConfiguration.java)
- [`UpmsSecurityProperties`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java)
- [`DepartmentService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/DepartmentService.java)
- [`PasswordResetService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/PasswordResetService.java)
- [`PermissionService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/PermissionService.java)
- [`RoleService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/RoleService.java)
- [`UserService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/UserService.java)
- [`VerificationCodeService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/service/VerificationCodeService.java)
- [`AccessDecisionService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/service/AccessDecisionService.java)
- [`UserPermissionService`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/service/UserPermissionService.java)

Web → App → Domain Gateway → Infrastructure；认证适配位于 web，连接 UPMS 凭证校验与通用 AuthServer。

```text
Client Service / Web Controller → 应用服务编排 → 领域服务 / Gateway → 基础设施实现
```

#### 部门树和负责人

建部门时锁住父节点后计算层级。移动通过 `DepartmentGateway.move` 按 ID 顺序锁定源节点和目标父节点，再逐层锁定子树。每批最多传入 500 个父节点或更新 500 个子节点。发现目标在子树内或重复经过同一节点时抛出业务异常，整笔移动回滚。读取树时按父 ID 建立索引并迭代遍历，顶级兼容旧数据的 `NULL` 和 `"0"`，写入统一用 `"0"`。树装配由应用层负责，已移除未使用的 `DepartmentGateway.buildTree`。

普通资料更新不写父节点和层级。负责人指派、用户转部门及删除用户都先锁用户，再写或锁部门。删除按 `leader_user_id` 索引清空关联并更新审计时间。自定义 Gateway 应遵守相同的事务和锁定顺序。

#### 用户分页与关联装配

`UserService.getUserById(IdQuery)` 和 `getUserById(String)` 都在公开入口开启独立的只读 `REPEATABLE_READ` 事务。用户资料、直接角色和部门名称来自同一个快照。创建和更新用户时直接在写事务内装配返回值，保留本次写入的资料和角色变化。

`UserService.queryUsers` 在独立的只读可重复读事务内执行计数、分页和关联查询。外层未提交的写入在本次查询中不可见。单页内数据一致，跨请求翻页期间发生的增删仍可能影响 OFFSET 的位置。

自定义 `UserGateway` 使用 `search(PageQuery, Filter)` 替代原分页重载。计数和记录共享筛选谓词，默认 JDBC 查询通过 `POSITION` 匹配字面子串，列表不读取密码散列。排序字段从枚举映射为固定 SQL。

空页只计数。非空页通过 `RoleGateway.findRoleIdsByUserIds` 获取直接关系，再以 `RoleGateway.findByIds` 和 `DepartmentGateway.findNamesByIds` 批量读取去重后的角色和部门。每批最多 256 个 ID，保留用户分页顺序和停用角色，不展开继承权限。

#### 用户角色并发控制

权限变更在同一事务内执行。自定义 `PermissionGateway.lockForUpdate` 需按 ID 顺序锁定当前权限与移动目标，新增和更新时用锁定读取沿父链检查缺失与环路。删除先锁目标，再锁定查询任一直接子节点，即使 MySQL 已建立可重复读快照也不能用旧快照判断是否允许删除。确认无子节点后清理角色关联，校验权限删除行数。

权限树按父 ID 分组后从根迭代挂载，分组和挂载耗时、辅助空间均为 O(n)，另有各层兄弟节点排序成本。完整树检查未挂载分支，用户菜单允许按可见性及授权过滤后只保留可达节点。同级按排序值和权限编码排列。

角色列表和树在只读可重复读事务内装配。自定义 `RoleGateway` 以 `search(PageQuery, Filter)` 替代旧的分页 `findAll(PageQuery)`，计数与分页共用条件。字段从枚举映射到固定 SQL 列，方向只取 ASC 或 DESC。树按排序值和 ID 读取全部角色。上级名称优先复用当前结果，缺失的通过 `findNamesByIds` 补齐。

`findPermissionIdsByRoleIds` 和 `findDepartmentIdsByRoleIds` 分别按角色分组读取关联。权限 ID 在整个结果中去重，经 `PermissionGateway.findSummariesByIds` 仅读取 ID、名称、编码和类型。每批最多 256 个 ID，不跨表 JOIN。默认实现非空列表执行计数、分页、两次关联查询，另有至多一次上级补查及每批一次权限摘要查询。空页只计数。整棵树读取一次角色，每批角色两次关联查询，每批去重权限一次摘要查询。

角色编辑在同一事务内按 ID 顺序锁定角色与移动目标。创建和移动时沿父链加锁校验环路，移动后逐层锁定子角色，仅写层级和更新时间。自定义 `RoleGateway` 需实现 `lockForUpdate`、`updateProfile`、`lockPermissionIds` 和 `lockDepartmentIds`，锁持续到事务结束。直接权限及自定义部门在角色锁内读取当前关联、比较预期集合，只对新增项检查启用状态并锁定目标，保留项沿用原关联 ID。

用户编辑、独立授权、撤销和删除以用户行锁串行化。自定义 `RoleGateway.replaceUserRoles` 必须在锁内读取当前直接角色，核对预期集合后只写差量。列表和详情通过 `User.isActive()` 输出 `canAssignRoles`，通过同一组锁定与过期标记计算 `canAssignRolesWhenEnabled`。用户编辑先更新启停状态，再处理角色差量。仅新增时在用户锁内重新检查启用、未锁定、账号和凭据均未过期，并按 ID 排序对新增角色取得共享锁，直到事务结束。角色删除先锁角色并检查子角色与成员。用户删除由 `UserGateway.deleteById` 在用户锁内清理关联。用户和角色引用部门时都使用共享锁，避免两个入口互相等待部门和角色的排他锁。

#### 登录历史分页

`LoginLogGatewayImpl` 的五个分页方法各自开启只读 `REQUIRES_NEW` 事务，隔离级别为 `REPEATABLE_READ`。总数和当页记录共享快照，超过末页仍返回实际总数。独立请求之间的新增或清理可能使偏移量分页的位置变化。登录日志统一按 `login_time DESC, id DESC` 排序。

个人历史查询使用 `user_id` 等值过滤。PostgreSQL 和 MySQL 的初始脚本以 `idx_login_user_time_id (user_id, login_time DESC, id DESC)` 替换原用户单列索引，保留按时间清理和按状态筛选的独立索引。已有库升级时需评审索引替换与 Flyway 校验和。

#### OAuth 首次开户

`OAuthLoginStrategy.authenticate` 挂起外层事务，完成提供方调用及绑定查询。独立 Spring Bean `OAuthRegistrationService` 在本地事务中读取注册策略，委托 `UserProvisioning` 校验资料、保存账号并写入初始角色，最后保存绑定。自定义用户、角色和绑定 Gateway 须加入同一事务，绑定须保证 `(provider, open_id)` 唯一。保存失败会回滚全部写入。重查未找到原绑定时拒绝登录。

外部身份必须非空且不超过 128 个字符，不截断 openId。可选昵称、头像和 unionId 为空或超出存储上限时忽略。验证结论仅用于新用户的对应联系方式，已有绑定登录不覆盖本地资料。

#### 账号写入与锁定

用户资料、改密、登录成功、登录失败和管理员锁定操作各自更新对应列。登录写入与改密核对当前密码摘要及账号可用状态，过期快照无法覆盖已提交的改密或锁定。登录成功还核对联系方式，并清零失败次数。自定义 `UserGateway` 实现须遵循相同的条件更新和事务边界。

资料更新时，姓名、邮箱、手机号的 `null` 表示不修改，空字符串写入 SQL `NULL`。邮箱和手机号的验证标记由同一条 SQL 根据写入前的字段值分别判定，忽略调用方传入的验证标记。两种数据库均要求用户归属部门。

密码登录失败在独立事务中用一条条件更新递增计数，到达阈值时同时设置临时锁。临时锁使用 `status=2` 和 `account_non_locked=false`，到期时按原锁定时间条件解锁并重读账号。手动锁定保留启用或禁用状态，覆盖临时锁后不再自动到期。管理员解锁会清空锁定时间和计数，只把临时锁状态恢复为启用，保留禁用状态。

#### 验证码存储

`VerificationCodeService` 通过领域端口 `VerificationCodeStore` 调用基础设施实现。默认由持久化自动配置注册 Caffeine 实现。
显式选择 Redis 时由 `UpmsRedisVerificationAutoConfiguration` 注册 Spring Data Redis 实现，Redis 依赖由宿主选择。
两种实现都允许宿主替换存储 Bean。登录和重置的隔离、期限及失败处理见[上级架构](ARCHITECTURE.md)。

#### 装配规则

- [`UpmsPersistenceAutoConfiguration`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/infrastructure/autoconfigure/UpmsPersistenceAutoConfiguration.java)
  独立登记六类默认 Gateway（User、Role、Permission、Department、LoginLog、UserOAuthBinding），逐接口
  `ConditionalOnMissingBean`，并通过 `beforeName` 先于 `UpmsAutoConfiguration` 装配；Converter 由唯一的 converter 包扫描纳入，不新增 Mapper 扫描。
- [`UpmsAutoConfiguration`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsAutoConfiguration.java)
  仅扫描 `app` 包，注册 `PasswordEncoder`（Delegating 编码及无前缀 BCrypt 匹配回退）、`UserPermissionService` 和
  `AccessDecisionService`。应用服务按构造依赖正常装配，缺少必需端口会暴露装配错误，不以粗粒度条件静默禁用整个 UPMS。
- 默认适配需要既有 `JdbcClient`/`NamedParameterJdbcTemplate`、Converter、Mapper、Clock 与 `IdGenerator`；缺失时失败，不把部分缺失误判为禁用全部服务。

#### 扩展契约

- [`LoginStrategy`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/strategy/LoginStrategy.java)：由实现方或调用方按接口定义对接。
- [`OAuthProvider`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/strategy/oauth/OAuthProvider.java)：由实现方或调用方按接口定义对接。
- [`DepartmentGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/DepartmentGateway.java)、[`LoginLogGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/LoginLogGateway.java)、[`PermissionGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/PermissionGateway.java)、[`RoleGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/RoleGateway.java)、[`UserGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/UserGateway.java)、[`UserOAuthBindingGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/UserOAuthBindingGateway.java)：
  由实现方或调用方按接口定义对接。

#### 配置归属

- [`UpmsSecurityProperties`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java)
  绑定 `loadup.modules.upms.security`。

#### 可靠敏感访问

`UserSensitiveReadService` 不依赖具体审计实现，通过 `ObjectProvider<SensitiveReadAudit>` 支持普通 UPMS 无审计部署；明文操作必须有
recorder。顺序为参数校验 → 租户范围内目标查询 → 最新角色及资源数据范围判定 → 可靠审计 → MapStruct
输出映射。任一步失败不返回原值。禁止超级管理员短路或根据请求参数关闭审计。

#### 授权批量读取

`UserPermissionService` 只在单次请求内保存角色索引。直接角色查询一次，按层加载未访问的上级，停用、缺失或重复节点截断。内存遍历保留直接角色及其祖先的原判定顺序。每批最多 256 个不同 ID，查询次数随继承深度及分片数变化。

- `LoginAuthorizationService` 重新核对账号状态。仅启用的直接角色产生角色码，父角色只贡献启用权限。权限详情按去重后的 ID 批量读取。
- 菜单按授权 ID 与启用且可见的菜单取交集，允许补齐无路径容器。未授权页面不能作为容器补入。
- 资源判定按精确权限码查找启用权限，分批筛选直接授予该权限的角色。仅为匹配角色批量读取自定义部门，并按授予角色分别判断。一次判定最多遍历一次相同的部门路径。
- `SensitiveSubjectReader` 通过独立 Spring Bean 建立快照边界，审计不占用该快照连接。

#### 权限与数据边界

- **domain**：`UserPermissionService` 计算有效角色及其继承权限；`AccessDecisionService` 先核对角色授权，再按授予角色的
  `DataScope` 检查资源所属人或部门。继承的权限使用授予该权限的角色的数据范围，循环角色链按已访问 ID 截断。
- **infrastructure**：`upms_user_role`、`upms_role_permission`、`upms_role_department` 是关系存储，通过 Spring JDBC
  访问；仓储实现不承载授权决策。
- **app**：`AccessCheckService` 将 client 请求映射为领域资源属性。登录凭证、登录方式和 OAuth 提供商模型属于应用内部策略，不暴露在
  client。Web 适配不公开可代填任意 userId 的判定端点，调用方须从可信身份上下文获取 userId。

#### 测试与数据生命周期

测试源码位于本模块 `src/test`。数据库集成测试使用 Testify 和 Testcontainers；`TestApplication` 只开启 Boot 自动配置，由正式自动配置负责装配顺序与条件判断，真实数据库不会替换为 Mock。

本地与 CI 共用 `application.yml` 的 SQL 初始化：先重置 UPMS 测试表及 Sequence 分配元数据，再执行 UPMS 初始迁移和 Database 提供的
`db/sequence/pg/schema.sql`。测试容器数据可清理；这些初始化脚本不得用于生产数据库。

测试使用 Database 的正式 ID 与事务装配。`UserServiceIT` 通过 `@TestifyTest` 注入 `FixtureSession`，再由 `given` 执行
`DepartmentUserFixture` 定义的计划。`UpmsAutoConfigurationTest`（过滤持久化/JDBC/ORM 类，验证自定义 Gateway 独立装配与原密码匹配）和
`UpmsPersistenceAutoConfigurationTest`（六类默认及逐项替换）仅验证 Bean 图，不替代真实数据库测试。架构测试
`ModuleBoundariesTest` 覆盖同一类路径上的 client、domain、app、infrastructure 与 web 包边界。

### loadup-modules-upms-web 实现

- [`UpmsWebAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java)
- [`UpmsAuthServerAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)
- [`UpmsAuthenticationProvider`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthenticationProvider.java)
- [`UpmsTokenController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/authserver/UpmsTokenController.java)
- [`AuthenticationController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/AuthenticationController.java)
- [`DepartmentController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/DepartmentController.java)
- [`PermissionController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/PermissionController.java)
- [`RoleController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/RoleController.java)
- [`UserController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/UserController.java)
- [`AccountSecurityController`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/AccountSecurityController.java)

Web → App → Domain Gateway → Infrastructure；认证适配连接 UPMS 凭证校验与通用 AuthServer。

```text
HTTP /api/** → Controller → App Service → Client DTO 响应
```

账号安全 Controller 只接受旧密码、新密码和确认值，用户 ID 取自 Resource Server 验证后的 `LoadUpUser`。登录记录查询按该 ID
过滤；管理员用户管理 API 与本人安全 API 分开授权。

`UpmsAuthenticationProvider` 在凭证校验完成后调用 core 的 `LoginAuthorizationService.load`。账号已失效时拒绝签发。角色码沿用 `ROLE_` 前缀规则，继承的权限不赋予父角色身份。

#### 装配规则

- [`UpmsWebAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java) 在
  `UpmsAutoConfiguration` 与审计模块自动配置之后导入 Controller 列表，是 Web 接口的自动配置入口。
- [`UpmsAuthServerAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)
  在 `UpmsAutoConfiguration` 与 SAS 自动配置之后注册 `UpmsAuthenticationProvider`、`/login` 安全过滤链和按
  `JwtEncoder` 条件创建的 `UpmsTokenController`；关闭 `loadup.security.auth-server.protocol-endpoints-enabled` 时不装配协议过滤链。
- 两个自动配置相互独立，只引入 Web Controller 或登录适配时仍可分别装配；默认持久化由 core 提供，消费方可逐接口替换 Gateway。

#### 可选审计桥接

`UserSensitiveController` 使用方法权限和认证主体调用 app；`SensitiveReadAuditConfiguration` 在可选 `AuditFacade` 存在时装配默认
recorder，并通过 `afterName` 保持在 `AuditAutoConfiguration` 之后。默认 recorder 的独立事务先提交审计元数据，异常不吞掉；无 audit
依赖时不装配默认 recorder，app 对明文访问默认拒绝。
