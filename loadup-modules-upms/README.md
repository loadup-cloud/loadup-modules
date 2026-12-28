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

启用时必须配置部门 ID。省略 `default-role-code` 表示不授予角色。注册时部门必须存在且启用。若配置了角色，角色也必须存在且启用，分配失败将回滚用户写入。邮箱和手机号不会自动验证。HTTP 放行与请求示例见 [Web 注册](loadup-modules-upms-web/README.md#自助注册)。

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

超级管理员通过 `POST /api/upms/user/list` 查询用户。例如 `{"keyword":"张","deptId":"10001","status":1,"page":1,"size":20}`。跨账号、昵称、姓名搜索使用 `keyword`，`username` 只筛选账号。详见[用户分页契约](loadup-modules-upms-client/README.md#用户分页)。结果保留直接分配的停用角色，联系方式仍按 WebMVC 规则脱敏。

## 用户角色分配

只有可用账号才能新增启用的角色。停用、锁定或过期的账号可保留和移除已有角色。停用的角色可以保留，移除后不能重新授予，直至角色启用。

编辑用户时，省略 `roleIds` 保留原关联，传空数组撤销全部直接角色。建议同时传入打开表单时读取的 `expectedRoleIds`。例如将 A 替换为 B 时提交 `{"id":"user1","roleIds":["B"],"expectedRoleIds":["A"]}`。如果直接角色已变化，接口返回 `UPMS_USER_ROLES_CHANGED` 并回滚本次资料更新。重新读取后再决定是否保存。未传预期集合时按目标集合覆盖。

## 角色查询

角色列表按数据库条件分页，每页最多 100 个角色。示例请求 `{"roleName":"运营","status":1,"page":1,"size":20,"sortBy":"sortOrder","sortOrder":"ASC"}`。名称为字面子串，编码、上级 ID 和状态精确匹配。列表与角色树批量读取直接权限摘要、授权部门和上级名称，保留停用权限以便核对和撤销。有效授权仍按启用状态和继承规则判断。

## 角色编辑与授权

管理端按改动字段调用 `/upms/role/update`。例如停用启用中的角色可提交 `{"id":"role1","status":0,"expectedStatus":1}`。停用保留原权限和自定义部门，可继续撤销，重新启用后才可新增。仅修改备注不改变角色层级、状态和授权。

替换直接权限、切换数据范围或调整授权部门时，调用方必须提供编辑前的对应值。若返回 `UPMS_ROLE_CHANGED`，重新读取角色并核对差异后再保存。详见[角色更新契约](loadup-modules-upms-client/README.md#角色更新)。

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
