# UPMS

用户、角色、权限和部门业务模块。UPMS 校验凭证，提供角色继承的 RBAC 授权及基于资源所属人、部门的数据范围判定；令牌签发由
AuthServer 完成。

账号安全自助接口由 `loadup-modules-upms-web` 提供：`GET /api/account/security/overview` 查看本人状态，
`GET /api/account/security/logins` 查看本人登录记录，`POST /api/account/security/password` 使用旧密码修改本人密码。用户 ID
从认证主体取得，不接受请求指定其他账号。新密码必须符合当前强度规则并与旧密码不同。管理员的锁定与解锁接口仍在
`/api/upms/user/**`。

登录失败达到配置阈值后临时锁定；到期后的下一次密码登录会自动解锁。管理员手动锁定不会自动解锁。HTTP 登录记录使用服务端观察到的
IP，不信任客户端传入的转发头。当前 JWT 为无状态令牌，修改密码或锁定账号不会立即撤销已签发令牌；已有令牌可用至其到期，后续撤销机制见
Roadmap。

## 引入

```xml
<dependency>
  <groupId>io.github.loadup-cloud</groupId>
  <artifactId>loadup-modules-upms-core</artifactId>
</dependency>
```

`core` 包含领域服务、应用服务与默认 JDBC 持久化装配，并保留 `domain`、`app`、`infrastructure` 包边界。仅共享协议时引入
`loadup-modules-upms-client`；需要 HTTP 接口或登录签发时引入 `loadup-modules-upms-web`。

`loadup-modules-upms-web` 内含 Controller 与 authserver 适配，通过
`POST /api/auth/login` 获取 JWT，并依赖 `loadup-components-oauth-server-core` 提供令牌签发与 SAS 集成。可设置
`loadup.security.auth-server.protocol-endpoints-enabled: false` 关闭 OAuth2 协议端点。

## 配置

```yaml
loadup:
  modules:
    upms:
      security:
        login:
          enable-failure-tracking: true
          max-fail-attempts: 5
          lock-duration: 30
```

`AuthenticationService.login` 是内部身份校验接口；HTTP 登录由 web 的 authserver 适配完成。需要预置用户注册与 RBAC HTTP 接口时，
再引入 `loadup-modules-upms-web`；也可以直接在应用 Controller 中调用 UPMS 服务。

### 自助注册

默认关闭。启用前先创建并启用注册部门，按需准备低权限角色。示例中的 ID 和角色编码需替换为宿主实际值。

```yaml
loadup:
  modules:
    upms:
      registration:
        enabled: true
        default-department-id: "10001"
        default-role-code: ROLE_USER
```

启用时必须配置部门 ID。省略 `default-role-code` 表示不授予角色。注册时部门必须存在且启用。若配置了角色，角色也必须存在且启用，分配失败将回滚用户写入。邮箱和手机号不会自动验证。HTTP 放行与请求示例见 [Web 注册](#自助注册)。

OAuth 首次登录与普通注册共用 `loadup.modules.upms.registration`。关闭注册后，已绑定的有效账号仍可登录，未绑定身份无法开户。启用后，两种入口使用相同的默认部门和初始角色。不会凭邮箱或手机号自动关联已有账号。

业务代码注入 `AccessCheckService`，调用
`check(new AccessCheckCommand(userId, permissionCode, ownerUserId, departmentId))`
。结果默认拒绝；仅当有效角色授予该权限，且该角色的数据范围匹配资源属性时放行。`@PreAuthorize` 可校验静态权限，资源级 ABAC
判定须显式调用此 API。

| 能力                    | 所属模块                                                  |
|-------------------------|-----------------------------------------------------------|
| 用户凭证校验与登录策略  | `loadup-modules-upms-core`（`app` 包）                    |
| 角色与权限数据          | `loadup-modules-upms-core`（`domain`、`infrastructure` 包） |
| RBAC + 资源属性判定 API | `loadup-modules-upms-client`、`-core`                     |
| 可选 HTTP Controller    | `loadup-modules-upms-web`                                 |
| SAS 用户认证适配        | `loadup-modules-upms-web`（`authserver` 包）              |
| 令牌签发与刷新          | `loadup-components-oauth-server-core`                     |
| Bearer 验签             | `loadup-components-oauth-server-core`                     |
| 方法级授权              | `loadup-components-authorization`                         |

## 授权读取

使用 Spring 管理的 `AccessCheckFacade`、`PermissionFacade` 和 `UserSensitiveReadFacade`。每次资源判定、用户权限查询、菜单读取及敏感资料授权分别使用独立的只读可重复读事务。登录成功后重新检查账号是否可用，并在同一个授权快照里组装直接角色和继承权限。已签发令牌的有效期不变。

已有事务中的调用会挂起外层事务，读取已提交数据。需要立即看到授权变更时，请在变更提交后发起查询。连接池容量需考虑嵌套调用期间的额外连接。

## 敏感数据展示与明文读取

普通 `UserDetailDTO` 的姓名、邮箱、手机号在 WebMVC JSON 输出中固定脱敏；内部对象与数据库保留原值。管理员也遵循同一展示规则。用户修改时省略敏感字段或传入 `null` 表示不变，显式空字符串表示清空。包含
`*` 的姓名、邮箱或手机号不能写入，避免把掩码保存为原数据。管理端编辑界面默认留空保留原值，填写新值可替换，勾选对应清空选项并保存可移除原值。
邮箱和手机号分别维护验证状态，重复提交相同值保留验证状态，替换或清空时仅重置对应标记。用户必须归属部门，修改时省略 `deptId` 保留原部门，空字符串会被拒绝。

`POST /api/upms/user/sensitive` 是独立明文读取入口，要求 JWT 静态 authority `upms:user:sensitive:read`
，并重新执行有效角色权限与目标用户数据范围的 RBAC/ABAC 校验。请求示例：

```json
{"id":"target-user-id","purpose":"CUSTOMER_SUPPORT"}
```

purpose 只允许 `PROFILE_CORRECTION`、`CUSTOMER_SUPPORT`、`SECURITY_REVIEW`。接口没有超级管理员绕过规则；需要显式配置权限及相应角色数据范围，不自动授予现有账号。返回
`result/data`，data 只含 id、realName、email、mobile；宿主通过 `loadup.webmvc.response-headers` 为该路径配置 `Cache-Control: no-store`。

明文返回前必须有 `SensitiveReadAudit` 同步持久化访问记录。消费工程显式引入 `loadup-modules-audit` 后，Web
适配器提供默认桥接，以独立事务记录 actor、目标 ID、用途与 traceId，不记录字段原文。缺失审计组件或写入/提交失败则拒绝明文；也可提供自己的可靠
recorder。

## 业务配置命名空间

模块专属配置统一使用 `loadup.modules.upms.*`，配置中心与消费工程需同步迁移旧前缀；登录策略为
`loadup.modules.upms.security.login`，OAuth 为 `loadup.modules.upms.security.oauth`。认证协议与令牌校验继续使用全局
`loadup.security.*`。

## 密码强度配置

在 ConfigCenter 发布键 `loadup.modules.upms.security.password-strength`，值填写 `normal` 或 `strong`。

| 选项             | 新密码要求                                                                                           |
|------------------|------------------------------------------------------------------------------------------------------|
| `normal`（默认） | 至少 8 个 Unicode 字符，最多 72 个 UTF-8 字节                                                        |
| `strong`         | 至少 12 个 Unicode 字符，须包含大写字母、小写字母、十进制数字和标点或符号，同样最多 72 个 UTF-8 字节 |

选择 ConfigCenter binder 由宿主负责。未配置 binder、远端键缺失或删除时，使用同名 Spring 配置，默认 `normal`
。已发布的合法值会动态生效，非法远端值记录告警并保留当前规则。创建用户、注册、修改和重置密码均使用当前规则。已有密码继续用于登录。

`GET /api/auth/password-policy` 公开当前规则名、最少字符数、UTF-8 字节上限及所需字符类型。Admin 的修改密码与重置密码表单读取此接口。

邮箱重置使用 `POST /api/auth/password-reset/code` 请求验证码，再调用 `POST /api/auth/password-reset` 提交账号、验证码及新密码。宿主应配置
`PasswordResetEmailSender`，验证码只发给账号已验证的邮箱。
短信重置仅供 Java `PasswordResetFacade` 使用。宿主提供 `PasswordResetSmsSender` 后，可调用 `sendSmsVerificationCode(mobile)`，再用
`verificationType=SMS` 提交 `resetPassword`。仅支持启用账号的已验证手机号。未配置发送器或发送失败时返回
`UPMS_PASSWORD_RESET_UNAVAILABLE`。现有 Web 重置接口只接受邮箱。

### 验证码存储

登录码与重置码按用途和渠道分开保存。有效期 5 分钟，最多校验 5 次，重发间隔 60 秒。登录码成功消费后可重新签发，重置码消费或投递失败后保留原冷却时间。
默认使用本地 Caffeine，`loadup.modules.upms.verification.capacity` 默认 10000。达到上限时拒绝新目标的签发，过期条目自动清理。单实例重启后本地验证码失效。

多实例宿主引入 `org.springframework.boot:spring-boot-starter-data-redis`，按 `spring.data.redis.*` 配置同一部署独享的 Redis，并在所有副本配置相同的密钥。

```yaml
loadup:
  modules:
    upms:
      verification:
        store: redis
        redis-secret: ${UPMS_VERIFICATION_REDIS_SECRET}
```

通过密钥管理服务注入至少 32 字节的随机密钥。Redis 模式需要 `StringRedisTemplate` 和执行单键 Lua 脚本的权限。缺少必要配置时启动失败，运行时 Redis 故障不会切换到本地。
切换存储或轮换密钥会使已有验证码不可用，应协调所有副本同步切换并提示用户重新申请。

## 部门管理

`POST /upms/department/update` 仅更新资料，已移除 `DepartmentUpdateCommand.parentId`。手机号和邮箱未传或为 `null` 时保留，传空字符串清空。
移动请调用 `POST /upms/department/move`，传入 `deptId` 和 `newParentId`。移至顶级时传字符串 `"0"`。移动同步更新所有后代的层级。
删除用户时会清空该用户负责的所有部门的负责人字段。部门和其他成员保留。

## 用户查询

列表和详情返回 `accountNonLocked` 和可空的锁定时间 `lockedTime`。`status=2` 表示临时锁定。手动锁定保留原启停状态，`accountNonLocked=false`。`canAssignRoles` 表示当前账号能否新增角色，要求账号已启用、未锁定、账号和凭据均未过期。仅在同次编辑将停用账号改为启用时，使用 `canAssignRolesWhenEnabled` 预判启用后的资格。两个字段均为只读提示，最终由后端在用户行锁内复核。保留或移除已有角色不受该资格限制。

超级管理员通过 `POST /api/upms/user/list` 查询用户。例如 `{"keyword":"张","deptId":"10001","status":1,"page":1,"size":20}`。跨账号、昵称、姓名搜索使用 `keyword`，`username` 只筛选账号。详见[用户分页契约](#用户分页)。结果保留直接分配的停用角色，联系方式仍按 WebMVC 规则脱敏。

## 用户角色分配

只有可用账号才能新增启用的角色。停用、锁定或过期的账号可保留和移除已有角色。停用的角色可以保留，移除后不能重新授予，直至角色启用。

编辑用户时，省略 `roleIds` 保留原关联，传空数组撤销全部直接角色。建议同时传入打开表单时读取的 `expectedRoleIds`。例如将 A 替换为 B 时提交 `{"id":"user1","roleIds":["B"],"expectedRoleIds":["A"]}`。如果直接角色已变化，接口返回 `UPMS_USER_ROLES_CHANGED` 并回滚本次资料更新。重新读取后再决定是否保存。未传预期集合时按目标集合覆盖。

## 角色查询

角色列表按数据库条件分页，每页最多 100 个角色。示例请求 `{"roleName":"运营","status":1,"page":1,"size":20,"sortBy":"sortOrder","sortOrder":"ASC"}`。名称为字面子串，编码、上级 ID 和状态精确匹配。列表与角色树批量读取直接权限摘要、授权部门和上级名称，保留停用权限以便核对和撤销。有效授权仍按启用状态和继承规则判断。

## 角色编辑与授权

管理端按改动字段调用 `/upms/role/update`。例如停用启用中的角色可提交 `{"id":"role1","status":0,"expectedStatus":1}`。停用保留原权限和自定义部门，可继续撤销，重新启用后才可新增。仅修改备注不改变角色层级、状态和授权。

替换直接权限、切换数据范围或调整授权部门时，调用方必须提供编辑前的对应值。若返回 `UPMS_ROLE_CHANGED`，重新读取角色并核对差异后再保存。详见[角色更新契约](#角色更新)。

## 权限层级

管理端完整权限树以 `null` 或 `"0"` 为根标记。上级缺失时返回 `UPMS_PARENT_PERMISSION_DOES_NOT_EXIST`，层级成环时返回 `UPMS_PERMISSION_HIERARCHY_CONTAINS_A_CYCLE`。更新时省略 `parentId` 保留当前上级，提交 `"0"` 移到根。删除前须先移走或删除全部直接子权限。用户菜单仅展示从可见根节点可达的授权分支，不把过滤后缺少上级的节点提升为根。

## 角色菜单

登录后以当前账号调用 `POST /api/upms/permission/user-menu`，请求体为 `{}`
。返回账号有效角色及继承角色可见的菜单，按层级和排序字段排列。为角色分配二级菜单后，启用且可见的无路径上级分组会自动显示。页面菜单单独授权，分组本身不授予其子菜单。

## 输入与安全约定

验证码不写日志，邮箱和手机号显式脱敏。敏感数据展示和明文读取约束见上文。

分页请求、DTO、HTTP
响应结构及共享时间规则见 [commons-dto 文档](../../loadup-framework/loadup-commons/loadup-commons-dto/README.md)。用户排序字段限于
`createdAt`、`username`、`nickname`、`id`，角色查询只接受已声明字段白名单。业务与持久化时间使用 Spring 共享的
Clock，默认采用系统本地时区。

## 错误码契约

公开错误枚举位于 `io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum`，错误码以 `UPMS_` 开头。服务/领域/仓储使用
`CommonException(enum)`；系统原因可作为 cause 保留，响应文案仅来自枚举。WebMVC 统一返回 HTTP 200 的
result/data。枚举码按稳定公开契约维护，不用字符串消息覆盖。

## Flyway 迁移目录

正式迁移位于 `db/migration/modules/{vendor}/upms/`。消费应用在
`spring.flyway.locations` 中显式加入 `classpath:db/migration/modules/{vendor}/upms`，与应用自己的迁移共同自动执行。
不要用共享根 `classpath:db/migration` 表达应用隔离；它也会扫描依赖 JAR。

UPMS 与其他业务一致发布 `client`、`core`、`web` 三个 JAR。`core` 内保留 `domain`/`app`/`infrastructure` 包边界，默认 Gateway 由
`UpmsPersistenceAutoConfiguration` 注册并先于 `UpmsAutoConfiguration`，消费方可逐接口替换 Gateway；`web` 内含 Controller 与
`authserver` 适配的独立自动配置。登录、JWT 身份、权限、路径、SQL 与部署配置保持不变。

## 按工件接入

### loadup-modules-upms-client

UPMS 对外 DTO、Command 与 Query 契约。

角色创建、密码修改与重置、角色和用户分页使用 record。Java 调用示例为 `RolePageQuery.builder().roleCode("ADMIN").build()`，读取字段使用 `query.roleCode()`。

#### 自助注册

`AuthenticationFacade.register(UserRegisterCommand)` 接收用户名、密码和可选昵称、邮箱、手机号。用户名为 3～30 位英文字母、数字或下划线，昵称最多 50 个字符，邮箱最多 100 个字符，手机号为 1 开头、第二位 3～9 的 11 位数字。密码遵循当前策略并保留首尾空白。其他字段去除首尾空白，可选空白值视为未提供，昵称默认使用用户名。

命令已改为五参数 record，删除未使用的 `captchaKey`、`captchaCode` 和 `smsCode`。调用方不指定部门、角色或验证标记。配置见 [注册策略](#自助注册)。

#### 设计

内部边界、依赖与源码入口见 [ARCHITECTURE.md](ARCHITECTURE.md#loadup-modules-upms-client-实现)。

#### 接入步骤

接入 HTTP 与登录签发时引入 `loadup-modules-upms-web`；程序化使用用例引入 `loadup-modules-upms-core`。
仅共享协议或判定契约时引入本模块。

#### 对外契约

- [`AccessCheckFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AccessCheckFacade.java)
- [`AuthenticationFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/AuthenticationFacade.java)
- [`UserQueryFacade`](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/facade/UserQueryFacade.java)

#### 密码重置

`PasswordResetFacade` 支持邮箱和短信。短信由宿主实现 [PasswordResetSmsSender](loadup-modules-upms-client/src/main/java/io/github/loadup/modules/upms/client/spi/PasswordResetSmsSender.java)。
发送器接收已验证的手机号和六位验证码，投递失败或无法确认时抛出异常，禁止记录收件人和验证码。未提供发送器时短信重置不可用。

```java
resets.sendSmsVerificationCode(mobile);
// After the user supplies the received code:
resets.resetPassword(new UserPasswordResetCommand(username, code, password, confirmation, "SMS"));
```

#### 用户分页

`UserFacade.getUserById` 的两个重载都读取独立的已提交快照，外层事务尚未提交的修改不可见。需要在提交前查看本次写入结果时，请使用 `createUser` 或 `updateUser` 返回的用户详情。

列表和详情返回 `accountNonLocked` 和可空的锁定时间 `lockedTime`。`status=2` 表示临时锁定。手动锁定保留原启停状态，`accountNonLocked=false`。`canAssignRoles` 表示当前账号能否新增角色，要求账号已启用、未锁定、账号和凭据均未过期。仅在同次编辑将停用账号改为启用时，使用 `canAssignRolesWhenEnabled` 预判启用后的资格。两个字段均为只读提示，最终由后端在用户行锁内复核。保留或移除已有角色不受该资格限制。

`UserFacade.queryUsers(UserPageQuery)` 将所有非空条件按 AND 组合，字符串去除首尾空白，空白条件忽略。

| 字段 | 匹配方式 |
|---|---|
| `keyword` | 账号、昵称、真实姓名任一字段包含该文本 |
| `username`、`nickname`、`realName` | 对应字段包含该文本，`%`、`_` 按字面匹配 |
| `email`、`mobile`、`deptId` | 完整值相等，部门不包含下级 |
| `status` | 0 停用、1 启用、2 临时锁定。手动锁定由独立标记维护 |

默认第 1 页，每页 20 条，最多 100 条。支持 `createdAt`、`username`、`nickname`、`id` 和 `ASC`、`DESC`。默认按创建时间降序，主排序值相同时按 ID 同向排序，空昵称排在最后。页码超出末页时仍返回筛选后的总数。

Java 全参构造器新增首个参数 `keyword`。原来用 `username` 实现跨字段搜索的调用方请改用 `UserPageQuery.builder().keyword("张").build()`。

#### 角色分页

`RoleFacade.queryRoles` 支持按 `sortOrder`、`roleName`、`roleCode` 升序或降序排列，默认按排序值升序，同值时始终按角色 ID 升序。字符串使用数据库排序规则，名称中的 `%` 和 `_` 按字面匹配。超过末页返回空集合及筛选后的总数。列表和树沿用 `RoleDTO`，其中 `permissions` 表示直接分配的权限摘要。

#### 角色更新

`RoleUpdateCommand` 仅提交有变化的字段。原值来自角色详情，集合按 ID 去重比较，顺序不影响结果。冲突返回 `UPMS_ROLE_CHANGED`，整次更新回滚。

| 操作 | 提交字段 | 必需的原值 |
| --- | --- | --- |
| 启用或停用 | `status` | `expectedStatus` |
| 替换直接权限 | `permissionIds` | `expectedPermissionIds` |
| 切换数据范围 | `dataScope` | `expectedDataScope`、`expectedDepartmentIds` |
| 调整自定义部门 | `departmentIds` | `expectedDataScope`、`expectedDepartmentIds` |

例如撤销权限 B 并保留 A，提交 `{"id":"role1","expectedPermissionIds":["A","B"],"permissionIds":["A"]}`。省略授权集合保留原关联，空数组清空。离开自定义范围会清空原部门。只有自定义范围可提交非空部门集合。单独追加权限使用 `RoleFacade.assignPermissionsToRole`。

#### 用户角色更新

`UserUpdateCommand.roleIds` 是目标直接角色集合，省略或为 null 则不改，空集合清空。可选的 `expectedRoleIds` 是编辑前的直接角色集合，提交角色变更时按集合比较，冲突返回 `UPMS_USER_ROLES_CHANGED`。单个角色的增删可调用 `RoleFacade.assignRoleToUser` 和 `removeRoleFromUser`。

#### 部门资料与移动

`DepartmentUpdateCommand` 不再接收 `parentId`。调用 `DepartmentFacade.moveDepartment(deptId, "0")` 可将部门移到顶级。
更新时省略 `mobile`、`email` 或传 `null` 会保留原值，传 `""` 清空对应字段。

#### 展示与明文 DTO

`UserDetailDTO` 的 realName/email/mobile 带 `@Masked`，用于 WebMVC 响应和诊断文本；内部服务返回的对象仍有原值。
`UserSensitiveQuery` 使用目标 ID 和枚举 `SensitiveReadPurpose`；独立 `UserSensitiveDTO` 仅由经过授权和可靠审计的 app
服务返回。明文 DTO 的 toString 不包含个人字段。

### loadup-modules-upms-core

`core` 自动带入 UPMS client 契约与默认 JDBC 持久化装配。仅共享协议或判定契约时引入 `loadup-modules-upms-client`；需要 HTTP
接口或登录签发时引入 [Web 适配](#loadup-modules-upms-web)。

用户、角色、权限和部门的领域模型、应用服务与默认持久化适配。`core` 在同一 JAR 内保留 `domain`、`app` 和
`infrastructure` 包边界。

`AccountSecurityService` 提供本人安全概览、按用户 ID 查询登录历史以及使用旧密码修改密码的应用入口。登录历史按登录时间倒序，同一时间按记录 ID 倒序。每次请求的总数和当页记录取自同一快照。HTTP 适配见
`loadup-modules-upms-web`。登录失败跟踪和临时锁定由 `loadup.modules.upms.security.login` 控制。创建用户和修改资料时可设置启用（1）或禁用（0），锁定操作使用专用接口。默认连续失败 5 次后临时锁定 30 分钟，到期后在密码登录时解除。管理员手动锁定不会因超时自动解除，解锁禁用账号后仍需单独启用。新密码强度使用
`loadup.modules.upms.security.password-strength`，默认 `normal`。宿主配置 ConfigCenter binder 后，该键可动态更新。

自定义持久化适配需要实现 `RoleGateway.findByIds`、`RoleGateway.findGrantingRoleIds` 和 `PermissionGateway.findByIds`。批量读取返回完整实体，授权角色查询仅返回指定候选中直接授予该权限的角色 ID。所有读取需使用同一事务数据源，详见 [授权批量读取](ARCHITECTURE.md#授权批量读取)。

#### 装配与配置

[自助注册](#自助注册) 默认关闭。通过 `loadup.modules.upms.registration` 配置初始部门和可选角色。启用后使用 Bean Validation 校验 Facade 请求，Boot 自动装配提供 `jakarta.validation.Validator`，手工装配时也需提供该 Bean。

自定义 `OAuthProvider` 仅在提供方明确确认当前联系方式时设置 `OAuthUserInfo.builder().email(address).emailVerified(true)` 或 `mobileVerified(true)`。缺少证明时默认为未验证。GitHub 公开资料中的邮箱不授予验证状态。邮箱和手机号按自助注册规则校验，空白值按缺失处理。更换联系方式会清除原验证标记。

默认验证码存储为有界本地缓存。跨副本共享时配置 `loadup.modules.upms.verification.store=redis`，按[验证码存储](#验证码存储)引入 Redis 并设置共享密钥。
自定义装配且不加载持久化自动配置时，需自行提供 `VerificationCodeStore`。

模块提供以下自动配置入口：

- `UpmsPersistenceAutoConfiguration`：在 `UpmsAutoConfiguration` 之前注册六类默认 Gateway 和本地验证码存储；每个接口均带
  `ConditionalOnMissingBean`，可由消费方逐接口替换。
- `UpmsRedisVerificationAutoConfiguration`：仅在显式指定 Redis 时装配共享验证码存储。
- `UpmsAutoConfiguration`：扫描 `app` 包注册应用服务、原密码编码规则和领域服务，不扫描 `infrastructure`。

| 前缀                           | 配置类                                                                                                                |
|--------------------------------|-----------------------------------------------------------------------------------------------------------------------|
| `loadup.modules.upms.security` | [`UpmsSecurityProperties`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/autoconfigure/UpmsSecurityProperties.java) |

#### 对外契约

- [`DepartmentGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/DepartmentGateway.java)
- [`LoginLogGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/LoginLogGateway.java)
- [`PermissionGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/PermissionGateway.java)
- [`RoleGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/RoleGateway.java)
- [`UserGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/UserGateway.java)
- [`UserOAuthBindingGateway`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/domain/gateway/UserOAuthBindingGateway.java)
- [`LoginStrategy`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/strategy/LoginStrategy.java)
- [`OAuthProvider`](loadup-modules-upms-core/src/main/java/io/github/loadup/modules/upms/app/strategy/oauth/OAuthProvider.java)

#### 受控明文读取

`UserSensitiveReadService.read(actorId, query)` 要求可信 actor、有效 RBAC/ABAC 和可用的可靠 `SensitiveReadAudit`。recorder
必须同步持久化且传播失败；缺失 recorder 时拒绝明文。输出 DTO 在审计成功后由 Spring MapStruct converter 构造。HTTP 入口由
web 适配提供；配置与授权示例见 [UPMS README](README.md)。

#### 测试

需要 Java 25、Maven Daemon（`mvnd`）和可用的 Docker。测试源码位于本模块 `src/test`，数据库集成测试使用 Testify 和
Testcontainers 默认启动 PostgreSQL，权限层级用例还覆盖 MySQL，各自使用对应方言的正式建表脚本。`application.yml` 默认激活 `test` profile，`application-test.yml` 与
`application-ci.yml` 分别配置本地和 CI 环境。

在 `loadup-modules` 仓库根目录运行单元测试与集成测试：

```bash
mvnd -B -ntp -T 1 clean verify \
  -pl :loadup-modules-upms-core -am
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

#### 用户角色维护

通过 `UserService.updateUser` 在同一事务中更新资料和直接角色。管理端传入 `expectedRoleIds` 防止过期表单覆盖并发授权。`UserRoleMembershipIT` 覆盖角色差量、停用账号及角色、并发授权与冲突回滚。

#### 部门维护

通过 `DepartmentFacade.updateDepartment` 修改部门资料。使用 `moveDepartment(deptId, newParentId)` 调整组织结构，顶级用 `"0"` 表示，根层级为 1。目标父部门必须存在且启用。删除负责人账号时，在同一事务中解除该账号的所有负责人关联。

`DepartmentServiceIT` 覆盖移至顶级、后代层级、环路拒绝、并发互移、联系方式清空、删除负责人与并发指派。

#### 部门与用户夹具

- **创建用户**。通过计划 `insert` 一个启用的部门，并 `reserve` 本例专属用户名。框架提交后调用真实的 `UserService.createUser`。断言返回的部门 ID、部门名称，以及实际落库的用户 ID、部门归属、状态和邮箱。
- **查询用户**。通过包含两个 `insert` 的计划在一个事务中先插入部门、再插入用户。查询真实 `UserService.getUserById` 并断言返回的部门信息。夹具用 `id + dept_id` 演示复合定位。
- 两条用例用独立标识和 Testify 生命周期管理数据。创建时用户 ID 由服务生成，框架按用例用户名清理。查询时框架用复合键清理用户，随后清理部门。

#### 数据准备与装配

- `TestApplication` 使用 `@SpringBootConfiguration` + `@EnableAutoConfiguration`，由正式自动配置提供服务、Gateway、Converter、Mapper
  和 Database 能力。
- PostgreSQL 先运行 `schema-test-postgresql.sql` 创建测试 schema。两种数据库随后执行 `schema-test.sql` 清理测试表，再执行对应方言的 UPMS 初始迁移和 Sequence 建表 SQL。本地及 CI 共用初始化顺序。
- `schema-test.sql` 仅重置测试数据库，包含清理旧 Sequence 表；真实消费工程仍应通过迁移管理 Sequence。

角色修改使用 `RoleService.updateRole`。通过 `RoleConsistencyIT` 核对同一权限快照的并发编辑、冲突回滚、停用时保留或撤销关联、切换数据范围和移动角色层级。请求示例见[角色更新契约](#角色更新)。

`PermissionHierarchyPostgresIT` 和 `PermissionHierarchyMySqlIT` 复用相同的删除与移动用例。先在一个事务读取子权限数量，再由另一事务移入子权限并提交，原事务必须拒绝删除。MySQL 用例显式使用 REPEATABLE READ，PostgreSQL 使用 READ COMMITTED。`UpmsAutoConfigurationTest` 覆盖完整树、深层链路与菜单过滤。

角色查询由 `RoleQueryPostgresIT` 和 `RoleQueryMySqlIT` 复用同组用例，覆盖字面子串、组合条件、排序并列、越界分页和直接授权。 `UpmsAutoConfigurationTest` 检查空页跳过关联、跨批共享权限去重及大权限集合分批读取。

分层与用例边界见 [ARCHITECTURE.md](ARCHITECTURE.md#loadup-modules-upms-core-实现)。

### loadup-modules-upms-web

模块自动引入 UPMS core、`loadup-components-oauth-server-core`、方法授权组件和 `loadup-components-webmvc`。Controller 声明
`/auth/register`、`/upms/**` 和 `/account/security/**`，由 `loadup-components-webmvc` 统一添加 `/api` 前缀并处理 `result`、`data`
和错误报文；认证拒绝由 Resource Server 处理。用户名密码登录由本模块的 authserver 适配提供 `/api/auth/login`；在
`loadup.security.resource-server.permit-all` 中放行应用开放的登录与注册路径。Admin 使用邮箱重置时同时放行上表中的规则查询和重置路径。

提供用户注册、用户、角色、权限、部门和本人账号安全的 Spring MVC Controller，以及授权服务器适配（登录签发与 SAS 集成）。
业务服务与默认持久化由 `loadup-modules-upms-core` 提供。

#### 自助注册

只有宿主启用 [注册策略](#自助注册) 并放行 `POST /api/auth/register` 时才提供匿名注册。业务开关默认关闭，关闭时合法请求进入 Facade 后返回 `UPMS_REGISTRATION_DISABLED`。

```json
{"username":"sample_user","password":"ExampleOnly_123!","email":"sample@example.org"}
```

成功返回 `UserDetailDTO`，不签发令牌。联系方式保持未验证。该接口不提供图形或短信验证码验证，要求此能力的宿主应保持关闭。

#### 登录接口

认证日志记录服务端观察到的客户端 IP；部署反向代理时应在可信网络边界处理转发地址，认证入口不会直接信任客户端提供的
`X-Forwarded-For`。已签发 JWT 在有效期内不会因改密或锁定自动撤销。

前端调用 `POST /api/auth/login`，以 JSON 提交 `{"username":"admin","password":"..."}`。成功响应的 `data` 包含
`accessToken`、`tokenType`、`expiresIn`；后续受保护请求携带 `Authorization: Bearer <accessToken>`。失败响应同样使用
`result`、`data` 报文。设置 `loadup.security.auth-server.protocol-endpoints-enabled: false` 可关闭不需要的 OAuth2 协议端点。

引入可选的 `loadup-components-springdoc` 后，可在 `/scalar` 查阅登录接口。Controller 的 `@Tag`、`@Operation`
和字段说明会显示在页面中；登录接口通过 `@SecurityRequirements` 声明公开访问。该接口还需在
`loadup.security.resource-server.permit-all` 中放行；实际访问规则以 Spring Security 配置为准。

#### HTTP 接口

Controller 接口使用 POST + JSON body。路径如下：

| 能力         | 路径与操作                                                                                                  |
|--------------|-------------------------------------------------------------------------------------------------------------|
| 用户注册     | `/api/auth/register`                                                                                        |
| 用户         | `/api/upms/user/{create,update,delete,detail,list,change-password,lock,unlock}`                             |
| 角色         | `/api/upms/role/{create,update,delete,detail,list,tree,assign-to-user,remove-from-user,assign-permissions}` |
| 权限         | `/api/upms/permission/{create,update,delete,detail,tree,user-menu}`                                         |
| 部门         | `/api/upms/department/{create,update,delete,detail,tree,move}`                                              |
| 本人账号安全 | `/api/account/security/{overview,logins,password}`                                                          |
| 密码规则查询 | `GET /api/auth/password-policy`                                                                             |
| 邮箱密码重置 | `POST /api/auth/password-reset/code`、`POST /api/auth/password-reset`                                       |
| 用户名密码登录 | `POST /api/auth/login`                                                                                      |

账号安全接口从认证主体取得用户 ID；改密请求只需 `oldPassword`、`newPassword`、`confirmPassword`。已签发 JWT 不会因改密立即失效。

引入可选的 `loadup-components-springdoc` 后，在 `/scalar` 浏览这些 Controller 的 OpenAPI 文档，或从 `/v3/api-docs` 获取
JSON。接口返回的 `result`、`data` 以实际 HTTP 报文为准；SpringDoc 默认从 Controller 返回类型生成模型。

各 Controller 使用 `@Tag` 分组、`@Operation` 说明操作；公开的注册与登录接口覆盖全局 Bearer 要求。模块只依赖 Swagger
注解，页面仍由集成方按需引入。

#### 配置

UPMS 登录策略使用 `loadup.modules.upms.security.login`，新密码强度使用 `loadup.modules.upms.security.password-strength`
，公开路径使用 `loadup.security.resource-server.permit-all`。

#### 接入步骤

需要 HTTP 管理接口或登录签发时引入 `loadup-modules-upms-web`，自动带入 core 与默认持久化；消费方可逐接口替换 Gateway。
仅程序化使用 UPMS 用例时引入 `loadup-modules-upms-core`。

#### 自动装配

- [`UpmsWebAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java)
- [`UpmsAuthServerAutoConfiguration`](loadup-modules-upms-web/src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)

设计边界与装配路径见 [ARCHITECTURE.md](ARCHITECTURE.md#loadup-modules-upms-web-实现)。

#### 明文查看

`POST /api/upms/user/sensitive`：JSON `{ "id": "target-user-id", "purpose": "CUSTOMER_SUPPORT" }`，返回原始姓名、邮箱和手机号。必须有
`upms:user:sensitive:read` authority 及角色数据范围授权；静态管理员角色本身不足以放行。请求不得缺少用途。

消费工程按需引入 `loadup-modules-audit`，默认装配可靠审计桥接；也可自行提供 `SensitiveReadAudit`
。审计缺失或失败拒绝返回原值。默认桥接以独立事务提交，记录元数据而非原文。HTTP body、网关/代理日志和浏览器缓存需要由集成方避免采集敏感原文；宿主通过
`loadup.webmvc.response-headers` 为 `/api/upms/user/sensitive` 配置 `Cache-Control: no-store`，模块不在 Controller 中手动设置响应头。

普通用户输出仍固定脱敏。编辑时省略敏感属性保持原值，不得回写掩码。完整约定见 [UPMS README](README.md)。
