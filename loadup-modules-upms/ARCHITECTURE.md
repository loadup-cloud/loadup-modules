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
