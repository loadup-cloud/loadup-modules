# LoadUp UPMS Web Adapter 架构

## 职责与边界

UPMS 的可选 HTTP 适配：Spring MVC Controller、可信请求上下文与授权，以及授权服务器适配（登录签发与 SAS 集成）。后者保留独立的
`authserver` 包与自动配置，可按条件启用。

## Maven 依赖边界

直接依赖的框架模块：

- `loadup-commons-dto`、`loadup-commons-error`
- `loadup-modules-upms-core`
- `loadup-components-authorization`、`loadup-components-webmvc`、`loadup-components-oauth-server-core`
- `loadup-modules-audit-client`（optional，敏感读取审计桥接）

直接依赖的外部坐标（不含测试与 provided scope）：

- `org.springframework.boot:spring-boot-starter-webmvc`、`spring-boot-starter-security`
- `org.springframework.security:spring-security-oauth2-jose`
- `com.fasterxml.jackson.core:jackson-annotations`

## 实现入口

主要入口文件：

- [`UpmsWebAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java)
- [`UpmsAuthServerAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)
- [`UpmsAuthenticationProvider`](src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthenticationProvider.java)
- [`UpmsTokenController`](src/main/java/io/github/loadup/modules/upms/authserver/UpmsTokenController.java)
- [`AuthenticationController`](src/main/java/io/github/loadup/modules/upms/web/AuthenticationController.java)
- [`DepartmentController`](src/main/java/io/github/loadup/modules/upms/web/DepartmentController.java)
- [`PermissionController`](src/main/java/io/github/loadup/modules/upms/web/PermissionController.java)
- [`RoleController`](src/main/java/io/github/loadup/modules/upms/web/RoleController.java)
- [`UserController`](src/main/java/io/github/loadup/modules/upms/web/UserController.java)
- [`AccountSecurityController`](src/main/java/io/github/loadup/modules/upms/web/AccountSecurityController.java)

## 分层与调用路径

Web → App → Domain Gateway → Infrastructure；认证适配连接 UPMS 凭证校验与通用 AuthServer。

```text
HTTP /api/** → Controller → App Service → Client DTO 响应
```

账号安全 Controller 只接受旧密码、新密码和确认值，用户 ID 取自 Resource Server 验证后的 `LoadUpUser`。登录记录查询按该 ID
过滤；管理员用户管理 API 与本人安全 API 分开授权。

`UpmsAuthenticationProvider` 在凭证校验完成后调用 core 的 `LoginAuthorizationService.load`。账号已失效时拒绝签发。角色码沿用 `ROLE_` 前缀规则，继承的权限不赋予父角色身份。

## 装配规则

- [`UpmsWebAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java) 在
  `UpmsAutoConfiguration` 与审计模块自动配置之后导入 Controller 列表，是 Web 接口的自动配置入口。
- [`UpmsAuthServerAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)
  在 `UpmsAutoConfiguration` 与 SAS 自动配置之后注册 `UpmsAuthenticationProvider`、`/login` 安全过滤链和按
  `JwtEncoder` 条件创建的 `UpmsTokenController`；关闭 `loadup.security.auth-server.protocol-endpoints-enabled` 时不装配协议过滤链。
- 两个自动配置相互独立，只引入 Web Controller 或登录适配时仍可分别装配；默认持久化由 core 提供，消费方可逐接口替换 Gateway。

## 可选审计桥接

`UserSensitiveController` 使用方法权限和认证主体调用 app；`SensitiveReadAuditConfiguration` 在可选 `AuditFacade` 存在时装配默认
recorder，并通过 `afterName` 保持在 `AuditAutoConfiguration` 之后。默认 recorder 的独立事务先提交审计元数据，异常不吞掉；无 audit
依赖时不装配默认 recorder，app 对明文访问默认拒绝。

## 设计取舍

保持组件职责独立：业务调用依赖公开契约，自动配置处理框架装配，基础设施细节留在实现层。AuthServer 适配与 Web 同属 HTTP
适配面，合并在同一 JAR 中发布；其包与自动配置保持独立，安全协议分工、登录、JWT 身份、权限和路径实现不变。

架构测试位于 core 模块的测试源集，覆盖同一类路径上的 client、domain、app、infrastructure 与 web 包边界。Testify 仅供测试使用。

集成方式与配置示例见 [README.md](README.md)。
