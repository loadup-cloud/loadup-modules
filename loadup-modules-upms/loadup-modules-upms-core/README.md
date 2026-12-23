# Loadup Modules UPMS Core

用户、角色、权限和部门的领域模型、应用服务与默认持久化适配。`core` 在同一 JAR 内保留 `domain`、`app` 和
`infrastructure` 包边界。

`AccountSecurityService` 提供本人安全概览、按用户 ID 查询登录历史以及使用旧密码修改密码的应用入口。登录历史按登录时间倒序，同一时间按记录 ID 倒序。每次请求的总数和当页记录取自同一快照。HTTP 适配见
`loadup-modules-upms-web`。登录失败跟踪和临时锁定由 `loadup.modules.upms.security.login` 控制。创建用户和修改资料时可设置启用（1）或禁用（0），锁定操作使用专用接口。默认连续失败 5 次后临时锁定 30 分钟，到期后在密码登录时解除。管理员手动锁定不会因超时自动解除，解锁禁用账号后仍需单独启用。新密码强度使用
`loadup.modules.upms.security.password-strength`，默认 `normal`。宿主配置 ConfigCenter binder 后，该键可动态更新。

自定义持久化适配需要实现 `RoleGateway.findByIds`、`RoleGateway.findGrantingRoleIds` 和 `PermissionGateway.findByIds`。批量读取返回完整实体，授权角色查询仅返回指定候选中直接授予该权限的角色 ID。所有读取需使用同一事务数据源，详见 [授权批量读取](ARCHITECTURE.md#授权批量读取)。

## 引入

```xml
<dependency>
    <groupId>io.github.loadup-cloud</groupId>
    <artifactId>loadup-modules-upms-core</artifactId>
</dependency>
```

`core` 自动带入 UPMS client 契约与默认 JDBC 持久化装配。仅共享协议或判定契约时引入 `loadup-modules-upms-client`；需要 HTTP
接口或登录签发时引入 [Web 适配](../loadup-modules-upms-web/README.md)。

## 装配与配置

[自助注册](../README.md#自助注册) 默认关闭。通过 `loadup.modules.upms.registration` 配置初始部门和可选角色。启用后使用 Bean Validation 校验 Facade 请求，Boot 自动装配提供 `jakarta.validation.Validator`，手工装配时也需提供该 Bean。

自定义 `OAuthProvider` 仅在提供方明确确认当前联系方式时设置 `OAuthUserInfo.builder().email(address).emailVerified(true)` 或 `mobileVerified(true)`。缺少证明时默认为未验证。GitHub 公开资料中的邮箱不授予验证状态。邮箱和手机号按自助注册规则校验，空白值按缺失处理。更换联系方式会清除原验证标记。

默认验证码存储为有界本地缓存。跨副本共享时配置 `loadup.modules.upms.verification.store=redis`，按[验证码存储](../README.md#验证码存储)引入 Redis 并设置共享密钥。
自定义装配且不加载持久化自动配置时，需自行提供 `VerificationCodeStore`。

模块提供以下自动配置入口：

- `UpmsPersistenceAutoConfiguration`：在 `UpmsAutoConfiguration` 之前注册六类默认 Gateway 和本地验证码存储；每个接口均带
  `ConditionalOnMissingBean`，可由消费方逐接口替换。
- `UpmsRedisVerificationAutoConfiguration`：仅在显式指定 Redis 时装配共享验证码存储。
- `UpmsAutoConfiguration`：扫描 `app` 包注册应用服务、原密码编码规则和领域服务，不扫描 `infrastructure`。

| 前缀                           | 配置类                                                                                                                |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------|
| `loadup.modules.upms.security` | [`UpmsSecurityProperties`](src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java) |

## 对外契约

- [`DepartmentGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/DepartmentGateway.java)
- [`LoginLogGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/LoginLogGateway.java)
- [`PermissionGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/PermissionGateway.java)
- [`RoleGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/RoleGateway.java)
- [`UserGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/UserGateway.java)
- [`UserOAuthBindingGateway`](src/main/java/io/github/loadup/modules/upms/domain/gateway/UserOAuthBindingGateway.java)
- [`LoginStrategy`](src/main/java/io/github/loadup/modules/upms/app/strategy/LoginStrategy.java)
- [`OAuthProvider`](src/main/java/io/github/loadup/modules/upms/app/strategy/oauth/OAuthProvider.java)

## 受控明文读取

`UserSensitiveReadService.read(actorId, query)` 要求可信 actor、有效 RBAC/ABAC 和可用的可靠 `SensitiveReadAudit`。recorder
必须同步持久化且传播失败；缺失 recorder 时拒绝明文。输出 DTO 在审计成功后由 Spring MapStruct converter 构造。HTTP 入口由
web 适配提供；配置与授权示例见 [UPMS README](../README.md)。

## 测试

需要 Java 25、Maven Daemon（`mvnd`）和可用的 Docker。测试源码位于本模块 `src/test`，数据库集成测试使用 Testify 和
Testcontainers 默认启动 PostgreSQL，权限层级用例还覆盖 MySQL，各自使用对应方言的正式建表脚本。`application.yml` 默认激活 `test` profile，`application-test.yml` 与
`application-ci.yml` 分别配置本地和 CI 环境。

在 `loadup-modules` 仓库根目录运行单元测试与集成测试：

```bash
mvnd -B -ntp -T 1 clean verify \
  -pl :loadup-framework-bom,:loadup-modules-upms-core -am
```

从相邻的 Testify 源码接入时，先在 `loadup-testify` 根目录安装新版 Starter：

```bash
mvnd -B -ntp -T 1 clean install -DskipTests
```

定向运行部门与用户的两个集成测试：

```bash
mvnd -B -ntp -T 1 clean verify \
  -pl :loadup-modules-upms-core -am \
  -Dskip.unit.tests=true -Dit.test=UserServiceIT \
  -Dfailsafe.failIfNoSpecifiedTests=false
```

`test` 阶段只运行 Surefire 单测，`verify` 才会执行和检查 Failsafe 集成测试。报告分别位于 `target/surefire-reports` 与
`target/failsafe-reports`；Failsafe verify 失败时先查看具体用例异常。

## 用户角色维护

通过 `UserService.updateUser` 在同一事务中更新资料和直接角色。管理端传入 `expectedRoleIds` 防止过期表单覆盖并发授权。`UserRoleMembershipIT` 覆盖角色差量、停用账号及角色、并发授权与冲突回滚。

## 部门维护

通过 `DepartmentFacade.updateDepartment` 修改部门资料。使用 `moveDepartment(deptId, newParentId)` 调整组织结构，顶级用 `"0"` 表示，根层级为 1。目标父部门必须存在且启用。删除负责人账号时，在同一事务中解除该账号的所有负责人关联。

`DepartmentServiceIT` 覆盖移至顶级、后代层级、环路拒绝、并发互移、联系方式清空、删除负责人与并发指派。

## 部门与用户夹具

- **创建用户**。通过计划 `insert` 一个启用的部门，并 `reserve` 本例专属用户名。框架提交后调用真实的 `UserService.createUser`。断言返回的部门 ID、部门名称，以及实际落库的用户 ID、部门归属、状态和邮箱。
- **查询用户**。通过包含两个 `insert` 的计划在一个事务中先插入部门、再插入用户。查询真实 `UserService.getUserById` 并断言返回的部门信息。夹具用 `id + dept_id` 演示复合定位。
- 两条用例用独立标识和 Testify 生命周期管理数据。创建时用户 ID 由服务生成，框架按用例用户名清理。查询时框架用复合键清理用户，随后清理部门。

## 数据准备与装配

- `TestApplication` 使用 `@SpringBootConfiguration` + `@EnableAutoConfiguration`，由正式自动配置提供服务、Gateway、Converter、Mapper
  和 Database 能力。
- PostgreSQL 先运行 `schema-test-postgresql.sql` 创建测试 schema。两种数据库随后执行 `schema-test.sql` 清理测试表，再执行对应方言的 UPMS 初始迁移和 Sequence 建表 SQL。本地及 CI 共用初始化顺序。
- `schema-test.sql` 仅重置测试数据库，包含清理旧 Sequence 表；真实消费工程仍应通过迁移管理 Sequence。

角色修改使用 `RoleService.updateRole`。通过 `RoleConsistencyIT` 核对同一权限快照的并发编辑、冲突回滚、停用时保留或撤销关联、切换数据范围和移动角色层级。请求示例见[角色更新契约](../loadup-modules-upms-client/README.md#角色更新)。

`PermissionHierarchyPostgresIT` 和 `PermissionHierarchyMySqlIT` 复用相同的删除与移动用例。先在一个事务读取子权限数量，再由另一事务移入子权限并提交，原事务必须拒绝删除。MySQL 用例显式使用 REPEATABLE READ，PostgreSQL 使用 READ COMMITTED。`UpmsAutoConfigurationTest` 覆盖完整树、深层链路与菜单过滤。

角色查询由 `RoleQueryPostgresIT` 和 `RoleQueryMySqlIT` 复用同组用例，覆盖字面子串、组合条件、排序并列、越界分页和直接授权。 `UpmsAutoConfigurationTest` 检查空页跳过关联、跨批共享权限去重及大权限集合分批读取。

分层与用例边界见 [ARCHITECTURE.md](ARCHITECTURE.md)。
