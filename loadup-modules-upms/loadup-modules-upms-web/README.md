# UPMS Web 适配

提供用户注册、用户、角色、权限、部门和本人账号安全的 Spring MVC Controller，以及授权服务器适配（登录签发与 SAS 集成）。
业务服务与默认持久化由 `loadup-modules-upms-core` 提供。

## 引入

```xml
<dependency>
  <groupId>io.github.loadup-cloud</groupId>
  <artifactId>loadup-modules-upms-web</artifactId>
</dependency>
```

模块自动引入 UPMS core、`loadup-components-oauth-server-core`、方法授权组件和 `loadup-components-webmvc`。Controller 声明
`/auth/register`、`/upms/**` 和 `/account/security/**`，由 `loadup-components-webmvc` 统一添加 `/api` 前缀并处理 `result`、`data`
和错误报文；认证拒绝由 Resource Server 处理。用户名密码登录由本模块的 authserver 适配提供 `/api/auth/login`；在
`loadup.security.resource-server.permit-all` 中放行应用开放的登录与注册路径。Admin 使用邮箱重置时同时放行上表中的规则查询和重置路径。

## 自助注册

只有宿主启用 [注册策略](../README.md#自助注册) 并放行 `POST /api/auth/register` 时才提供匿名注册。业务开关默认关闭，关闭时合法请求进入 Facade 后返回 `UPMS_REGISTRATION_DISABLED`。

```json
{"username":"sample_user","password":"ExampleOnly_123!","email":"sample@example.org"}
```

成功返回 `UserDetailDTO`，不签发令牌。联系方式保持未验证。该接口不提供图形或短信验证码验证，要求此能力的宿主应保持关闭。

## 登录接口

认证日志记录服务端观察到的客户端 IP；部署反向代理时应在可信网络边界处理转发地址，认证入口不会直接信任客户端提供的
`X-Forwarded-For`。已签发 JWT 在有效期内不会因改密或锁定自动撤销。

前端调用 `POST /api/auth/login`，以 JSON 提交 `{"username":"admin","password":"..."}`。成功响应的 `data` 包含
`accessToken`、`tokenType`、`expiresIn`；后续受保护请求携带 `Authorization: Bearer <accessToken>`。失败响应同样使用
`result`、`data` 报文。设置 `loadup.security.auth-server.protocol-endpoints-enabled: false` 可关闭不需要的 OAuth2 协议端点。

引入可选的 `loadup-components-springdoc` 后，可在 `/scalar` 查阅登录接口。Controller 的 `@Tag`、`@Operation`
和字段说明会显示在页面中；登录接口通过 `@SecurityRequirements` 声明公开访问。该接口还需在
`loadup.security.resource-server.permit-all` 中放行；实际访问规则以 Spring Security 配置为准。

## HTTP 接口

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

## 配置

UPMS 登录策略使用 `loadup.modules.upms.security.login`，新密码强度使用 `loadup.modules.upms.security.password-strength`
，公开路径使用 `loadup.security.resource-server.permit-all`。

## 接入步骤

需要 HTTP 管理接口或登录签发时引入 `loadup-modules-upms-web`，自动带入 core 与默认持久化；消费方可逐接口替换 Gateway。
仅程序化使用 UPMS 用例时引入 `loadup-modules-upms-core`。

## 自动装配

- [`UpmsWebAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/web/UpmsWebAutoConfiguration.java)
- [`UpmsAuthServerAutoConfiguration`](src/main/java/io/github/loadup/modules/upms/authserver/UpmsAuthServerAutoConfiguration.java)

设计边界与装配路径见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 明文查看

`POST /api/upms/user/sensitive`：JSON `{ "id": "target-user-id", "purpose": "CUSTOMER_SUPPORT" }`，返回原始姓名、邮箱和手机号。必须有
`upms:user:sensitive:read` authority 及角色数据范围授权；静态管理员角色本身不足以放行。请求不得缺少用途。

消费工程按需引入 `loadup-modules-audit`，默认装配可靠审计桥接；也可自行提供 `SensitiveReadAudit`
。审计缺失或失败拒绝返回原值。默认桥接以独立事务提交，记录元数据而非原文。HTTP body、网关/代理日志和浏览器缓存需要由集成方避免采集敏感原文；宿主通过
`loadup.webmvc.response-headers` 为 `/api/upms/user/sensitive` 配置 `Cache-Control: no-store`，模块不在 Controller 中手动设置响应头。

普通用户输出仍固定脱敏。编辑时省略敏感属性保持原值，不得回写掩码。完整约定见 [UPMS README](../README.md)。
