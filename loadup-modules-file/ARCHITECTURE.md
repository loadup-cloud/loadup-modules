# File Resources 架构

## 边界

`FileResourceService` 管理业务文件 ID、所有者、元数据、引用和删除状态。它通过 `DfsTemplate` 存取字节，不重新实现本地文件、数据库或对象存储
binder。`FileResourceGateway` 隔离 PostgreSQL；可选 Web 模块负责身份与 HTTP 流式传输。模块不依赖 UPMS 或审计中心。

```mermaid
sequenceDiagram
    participant App as 调用方
    participant File as FileResourceService
    participant DFS as DFS binder
    participant DB as PostgreSQL
    App->>File: 上传文件
    DFS->>File: 分配对象 ID
    File->>DB: 独立登记 UPLOADING
    File->>DFS: 保存文件字节
    File->>DB: 条件发布 ACTIVE 或 STAGED
    alt 元数据提交成功
        File-->>App: 返回业务文件 ID
    else 元数据写入失败
        File->>DB: 由扫描器核对已提交状态
        File-->>App: 返回失败
    end
```

## 数据与一致性

`file_resource` 记录业务 ID 与 DFS storage ID、所有者、文件名、大小、类型、provider、状态和时间戳，不含 `tenant_id` 行列；
`file_resource_reference` 记录业务引用，唯一键避免同一关联重复。引用增加与删除申请都先锁定文件行，再检查状态或引用计数，从而阻止“删除检查后又加引用”的竞态。

上传时挂起外层事务，先独立登记 UPLOADING 再写入 DFS。恢复外层事务后按对象 ID 和 provider 条件发布。提交结果未知时保留记录，避免误删已发布对象。
事务内请求清理时，File 在提交后从事务外读取已提交的记录，再删除 DFS 对象并置为 `DELETED`。
清理失败保留 `PENDING_DELETE`，可通过 `cleanupPending` 重试。批量清理在业务事务外运行，只处理已提交的删除意图。
启用 Scheduler 后，file.resource.cleanup 每分钟认领超过 24 小时的 UPLOADING 和 STAGED 并重试 PENDING_DELETE。外层事务上传要求连接池有独立连接余量。

## 安全与部署

Web 入口从受信认证主体取得 owner，不接受请求体覆盖；DFS 对象命名空间由部署配置固定。关系型元数据使用固定
`loadup.database.schema`，不按 `tenant_id` 行过滤，也不存在运行时 schema
路由，详见[数据库 README](../../loadup-framework/loadup-components/data/loadup-components-database/README.md)
。只有所有者和超级管理员可读取或删除文件。Web
下载采用附件模式、`nosniff` 和流式传输；不会生成公开直链。业务引用不自动授予文件读取权限，业务域需要单独决定谁能查看附件。

HTTP 上传受 Spring Multipart 大小限制。对高风险文件类型的病毒扫描、内容审核、下载水印、保留期限和跨租户共享应在消费应用的业务规则中实现；首版不开放公开访问。

接入方式见 [README.md](README.md)。

## COLA 职责与装配

```text
web → app → domain
       ↓       ↑
     client  infrastructure → PostgreSQL / Flyway
```

- client 定义不可变请求和 DTO，domain 保留领域模型与 `FileResourceGateway` 端口；应用边界由 `FileDTOConverter` 以
  MapStruct Spring 模式映射。
- `FilePersistenceAutoConfiguration` 归 infrastructure，按 DataSource 和 `loadup.modules.file.enabled` 提供默认
  Gateway，消费者可覆盖接口 Bean。
- app 在持久化装配和 DFS binder 装配之后检查 `FileResourceGateway` 与 `DfsTemplate`，两者可用时创建
  `FileResourceService`。
  生成的 converter 通过显式 `@Import` 注册。
- web 只负责路由、可信身份/租户、方法授权和 HTTP 投影；请求契约归 client。全局响应、Jackson 与 `/api` 前缀由 WebMVC 组件处理。
- 仓储使用 Spring JDBC，保留租户、锁与状态条件更新；无外键场景下，引用创建和删除请求在同一事务锁定并校验父记录。初始 Flyway
  脚本针对 PostgreSQL 新库。
- 所有子模块 parent 指向根 `loadup-parent`，所有内部依赖坐标由 BOM 管理。

配置契约迁移到 `loadup.modules.file.*`，不保留旧前缀别名。自动装配、覆盖默认 Gateway 和关闭功能的回归源码见
`FileAutoConfigurationTest`；真实数据库与 HTTP 验收由消费工程完成。

## 公共边界与映射约束

Facade 是 client 的业务契约，应用服务直接实现；Controller 和跨模块消费者依赖 Facade。domain 保留业务状态、规则与
Gateway，表示层字段转换交给 Spring 管理的 MapStruct。共享配置固定 Spring 模式、构造器注入和目标字段严格校验。

写入方显式分配 ID。普通 Spring Data JDBC 聚合写入由框架自动审计维护审计时间，手写 SQL 显式维护 `created_at`/`updated_at`。业务表按部署 schema 隔离。需要保留历史时显式定义状态与读写条件，删除记录使用 `DELETE`。

所有数据对象的诊断文本使用 commons-json；诊断序列化与真实 API JSON 分离，避免因 HTTP 脱敏设置改变日志中的凭证披露规则。

## Client 入参与分页边界

client.command 表达业务写动作，client.query 表达只读条件；Controller 和 Facade 共用入参契约。模块专用 PageDTO 已移除，app
将领域分页对象映射为 commons-dto 的 PageDTO；Web 输出 PageResponse，避免分页结构随模块变化。领域 Gateway 的分页返回值不携带
HTTP envelope。

## 通用输入与时间约定

分页缺省 page=1、size=20，size 上限 100；非法输入使用稳定业务错误码。业务时间与持久化使用 Spring 共享的
Clock，默认采用系统本地时区；测试或消费工程可提供 Clock Bean 覆盖默认值。

## 错误码契约

公开错误枚举位于 `io.github.loadup.modules.file.client.error.FileResultCodeEnum`，错误码以 `FILE_` 开头。服务/领域/仓储使用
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

## 迁移顺序

BaseDO 补字段脚本版本为 V20261010000101，排在 V20261002000003 建表之后。旧 12 位版本号会导致空库先 ALTER
未建表，现已修正。已执行旧版迁移的消费工程需核对 Flyway 历史后再升级，框架不自动重写迁移记录。

## 直传会话

`file_upload` 持久化所有者、文件长度、S3 分片 ID、有效期和状态。对外上传授权只包含一次 PUT 所需的预签名 URL 与请求头。
签名、完成与归档均通过会话锁核对所有者和状态。前端只能写 `temp/`，业务目录只由后台复制写入。

```mermaid
stateDiagram-v2
    [*] --> OPEN
    OPEN --> READY: S3 对象大小与分片校验通过
    READY --> QUEUED: 独立文件确认或业务事务提交
    QUEUED --> ARCHIVED: S3 复制成功且文件记录提交
    QUEUED --> ARCHIVE_FAILED: 确认临时源不可归档
```

处理器在短事务内领取已提交的会话，归档复制及临时清理在事务外执行。领取租约为十分钟，到期后其他实例可重新领取。
写入文件记录、业务引用及会话终态时重新锁定当前领取标识，旧领取者无法提交。
S3 复制使用确定性目的键，复制成功后数据库提交失败时，后续领取复用已复制的对象并补齐元数据。
独立文件的归档目标由 File 模块固定，会话的业务引用字段为空。业务附件沿用调用方事务登记的目标，处理器归档时同时写入文件引用。
`QUEUED` 记录保留临时源供归档重试。其他会话在到期加一小时后清理，未完成的多段上传先 abort。
已归档和归档失败的会话保留业务关联，用于状态查询。

### 上传状态持久化

上传和维护服务通过应用端口 FileUploadPort 访问上传记录。端口定义上传状态、记录和状态更新契约，JDBC 实现负责行映射和条件更新。测试替身使用同一端口。

## Web 适配

`FileResourceController` 是 `FileResourceService` 的可选 MVC 适配。自动配置在核心服务存在时才创建 Controller；JSON 响应复用全局
WebMVC envelope 和 SpringDoc，二进制下载使用 `StreamingResponseBody`，不进入 JSON 包装。

所有入口要求已认证，主体必须是资源服务器提供的 `LoadUpUser`，其 `userId` 作为文件所有者和访问主体。部署 code 由入口过滤器校验
，不从请求参数读取。超级管理员身份由 `ROLE_SUPER_ADMIN` authority 决定。

下载先检查元数据权限，流开始后再由服务检查一次权限并打开 DFS stream，响应完成时关闭 stream。删除入口调用事务化标记方法，返回后执行存储清理，保证
DFS 操作不会发生在尚未提交的删除事务内。存储失败留待 `/cleanup` 或计划任务重试。

接入与接口见 [README.md](README.md#web-适配)。
