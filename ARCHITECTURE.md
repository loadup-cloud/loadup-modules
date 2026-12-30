# 业务模块架构

当前实现与目标规范按各模块 POM 的实际声明区分。业务 JAR 统一为 client/core/web 三层：core 的同 JAR 自动配置按
PersistenceAutoConfiguration 显式约束装配顺序，宿主消费时仍可逐接口替换 Gateway；UPMS 的 `UpmsPersistenceAutoConfiguration`
先于 `UpmsAutoConfiguration` 注册默认 Gateway，`web` 内的 authserver 适配使用独立自动配置。

业务能力位于 `commons → components → modules → 消费工程` 的第三层。modules 只按业务领域组织聚合目录，模块边界按真实消费方式划分，
不把代码分层直接变成 Maven 模块边界。

所有业务目录共享同一结构：

```text
loadup-modules/
  loadup-modules-{business}/
    loadup-modules-{business}-client
    loadup-modules-{business}-core        # 同一 JAR 内保留 domain / app / infrastructure 包
    loadup-modules-{business}-web
```

Gotone 管理服务编码、系统账号和异步投递，站内信副本及收件状态由 Inbox
保存。[两者的事务与幂等边界](loadup-modules-inbox/ARCHITECTURE.md)。UPMS 在同一结构内提供用户、RBAC/ABAC 与账号安全能力，
authserver 登录与 SAS 适配位于 `loadup-modules-upms-web` 的独立包和自动配置。

## 宿主如何调用业务模块

```mermaid
flowchart LR
    U["HTTP 请求"] --> W["web 认证与参数适配"]
    W --> F["业务 Facade"]
    B["同进程调用方"] --> F
    F --> S["core 用例与事务"]
    S --> G["Gateway"]
    G --> J["默认 JDBC 实现"]
    G --> X["宿主替换实现"]
    J --> DB["模块业务表"]
```

只共享协议时引入 client。执行用例需要 core 和对应迁移，提供 HTTP 接口再引入 web。宿主负责配置安全链、数据源和 Flyway 路径。替换 Gateway 时要保持原用例的租户过滤、锁和事务语义。可对照 [Boot 装配](../loadup-boot/ARCHITECTURE.md) 和 [File 下载与清理](loadup-modules-file/ARCHITECTURE.md#web-适配)。

## 包与依赖

| 包 / 模块           | 职责                                    | 依赖边界                                    |
|---------------------|-----------------------------------------|---------------------------------------------|
| client              | Facade、Command、Query、DTO、消费方 SPI | 不依赖应用、HTTP 或持久化                   |
| core.domain         | 纯 Java 领域模型、规则、Gateway         | 不依赖 Spring、ORM、client DTO              |
| core.infrastructure | 持久化/外部系统适配、迁移               | 实现 domain Gateway                         |
| core.app            | 用例、事务、应用装配、MapStruct         | 依赖 client/domain，组合默认 infrastructure |
| web                 | Controller、可信请求上下文与授权、登录签发适配 | 依赖 core/client，复用全局 WebMVC/SAS |
| core 测试源集       | 单测和集成验证源码                      | 仅 test scope 使用运行模块                  |

Transfer client 自有公共枚举，domain 保留领域枚举，应用层通过 MapStruct/名称映射转换；domain 不依赖 client。UPMS 的
authserver 适配与 Web 同属 HTTP 适配面，合并在 web 中发布但保留独立包与自动配置。

应用服务依赖 Gateway 接口，公开返回 client DTO；HTTP 层使用可见字段投影，文件 storageId 与通知接收者等内部信息不暴露。MapStruct
统一使用 runtime.mapping.LoadUpMapStructConfig 和 Spring 注入，并直接声明 loadup-components-runtime 依赖。

## 装配与配置

业务模块的默认 Spring Data JDBC / Spring JDBC Gateway 与 Flyway 脚本归 core 的 `infrastructure` 包；持久化自动配置创建端口适配。
app 在其之后按 Gateway 和所需组件条件创建用例服务。消费者可替换 Gateway Bean。

配置为 `loadup.modules.<business>.*`。Web 一般按 `*-web` 依赖装配，Gotone 和 Inbox 另有各自的 Web 开关。全局安全协议由
`loadup.security.*` 管理。Enabled 开关控制 Bean，Flyway 的扫描范围由宿主迁移位置独立配置。

## 跨业务边界

Transfer core 通过 `file-client` 复用 File 模块的权限、业务引用和存储生命周期，由宿主装配 `FileResourceFacade`。UPMS web 通过
AuditFacade 记录敏感查询审计，web 的 Maven 可选依赖为 audit-client，自动配置通过 `@ConditionalOnClass(AuditFacade.class)` /
`@ConditionalOnBean(AuditFacade.class)` 装配并按 afterName 保持在 AuditAutoConfiguration 之后；upms-core 的 app/domain 不直接依赖审计模块。
商户事实归 Pay 的 merchantcenter，产品目录与合约事实归 Pay 的 productcenter，框架不再提供 merchant/contract 业务模块。

## 统一模块结构

原顶层 audit/dictionary/file/gotone/transfer 与各自 sibling web 已归入业务聚合目录。业务目录统一为 `client / core / web`
三个 JAR，domain/app/infrastructure 合并存储在 `core` 内并保留包边界；UPMS 的 authserver 适配位于 `web`。保留路由、JSON
字段、数据库历史脚本与事务语义。各模块 README 说明其定向验证范围；未执行的回归仍须单独记录，不能视作通过。

接入见 [README.md](README.md)，各领域的业务与一致性细节见所属 ARCHITECTURE。

## 发布版本管理

`loadup-modules-bom` 管理实际发布的业务 JAR，并通过 BOM 内的 `loadup.framework.version` 导入配套 Framework BOM。
本仓库 parent 继承 `loadup-framework` 的 Maven 插件配置，导入同版本 Modules BOM，以及由 `loadup.testify.version` 指定的内部测试工具
BOM。
公开 Modules BOM 不导入 Testify。
BOM 为独立无父 POM 模型，避免“父 POM 导入 BOM、BOM 又继承父 POM”的循环。

## Database 编译期处理器

持久化入口使用 Spring Data JDBC 或业务 SQL。普通 Spring Data JDBC 聚合 CRUD 复用 Framework 自动审计；手写 SQL 显式维护审计和业务时间。MapStruct 处理器版本通过 Framework BOM 管理。
