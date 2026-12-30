# File Resources

文件资源模块在 DFS 存储之上管理文件的业务元数据、归属、引用和删除生命周期。DFS 决定文件字节存在哪里；本模块提供可被业务引用的稳定文件
ID。适用于单体应用中的附件、头像和导出文件。

## 引入

引入 `loadup-modules-file-core` 和一个 DFS binder，例如 `loadup-components-dfs-binder-local`。应用需要 PostgreSQL
`DataSource`；Flyway 会执行 `V20261002000003__create_file_resource.sql`。可设置 `loadup.modules.file.enabled: false`
停用自动装配。HTTP API 另需 `loadup-modules-file-web`。

```xml
<dependency><groupId>io.github.loadup-cloud</groupId><artifactId>loadup-modules-file-core</artifactId></dependency>
<dependency><groupId>io.github.loadup-cloud</groupId><artifactId>loadup-components-dfs-binder-local</artifactId></dependency>
```

本地 binder 配置 `loadup.dfs.binder.local.base-path`；生产多节点环境请选择共享存储 binder，并配置其凭据和容量策略。本地启动器示例路径为
`./data/files`。

## 业务 API

注入 `FileResourceService`。`upload(ownerId, filename, contentType, size, InputStream)` 上传并记录元数据，调用者关闭输入流。返回的
`FileResource.id` 是业务文件 ID，`storageId` 仅供内部定位 DFS 对象。`get`、`list` 和 `download` 均校验租户及所有者，管理员权限由调用方传入；下载返回的
`FileDownloadResponse` 必须关闭。

业务记录落库后可调用 `attach(id, actorId, admin, referenceType, referenceId)` 建立引用。业务记录删除时调用
`detach`。有引用的文件不能删除。引用类型和引用 ID 只用于记录关联；业务系统负责确认引用对象的真实性及访问授权，不应把任意用户输入直接传给这两个
API。

`requestDeletion` 将无引用文件置为 `PENDING_DELETE`，事务提交后调用 `cleanup` 删除 DFS 对象并标记 `DELETED`。DFS 清理失败时可调用
`cleanupPending(limit)` 重试。宿主启用 Scheduler 后，`file.resource.cleanup` 每分钟重试删除并回收超期上传。

Web API 与配置见 [Web 适配说明](#web-适配)，设计见 [ARCHITECTURE.md](ARCHITECTURE.md)。

下载返回 File 自有的 `FileDownload`，调用方使用 `try-with-resources` 关闭内容流。结果携带实际读取的存储对象 ID 与字节数，便于调用方校验快照。

## 模块选择

本目录的 Maven 坐标 `loadup-modules-file` 为聚合 POM。业务接入选择具体 jar，版本由根 BOM 管理：

| 子模块                                           | 用途                                                                                  |
|--------------------------------------------------|---------------------------------------------------------------------------------------|
| `client` | 对外 DTO、请求契约；不依赖 Spring 或持久化实现                                        |
| `core`     | 领域模型、用例服务、DTO 映射、默认 Spring JDBC Gateway 与 Flyway 迁移；程序化接入入口 |
| [`web`](#web-适配)       | 可选 Spring MVC 适配；自动引入 core                                                   |

`FileResourceService` 现在位于 `io.github.loadup.modules.file.app.service`；公开结果位于
`io.github.loadup.modules.file.client.dto`。领域 Gateway 不引用客户端 DTO，也不引用数据库或 Spring API。HTTP
适配使用客户端契约，接口路径及 JSON 字段保持一致。

配置统一归入 `loadup.modules.file`：

```yaml
loadup:
  modules:
    file:
      enabled: true
      web:
        enabled: true
```

仅引入 core 时不注册 Controller；关闭 web 开关保留程序化服务，关闭模块 enabled 开关同时停止默认应用与持久化 Bean
装配。配置开关不控制
Flyway 对已在 classpath 上的脚本执行。不要在已有数据库重复复制迁移脚本。

## 公共分页与时间约定

分页请求、DTO、HTTP
响应结构及共享时间规则见 [commons-dto 文档](../../loadup-framework/loadup-commons/loadup-commons-dto/README.md)。

## 错误码契约

公开错误枚举位于 `io.github.loadup.modules.file.client.error.FileResultCodeEnum`，错误码以 `FILE_` 开头。服务/领域/仓储使用
`CommonException(enum)`；系统原因可作为 cause 保留，响应文案仅来自枚举。WebMVC 统一返回 HTTP 200 的
result/data。枚举码按稳定公开契约维护，不用字符串消息覆盖。

## Flyway 迁移目录

正式迁移位于 `db/migration/modules/{vendor}/file/`。消费应用在
`spring.flyway.locations` 中显式加入 `classpath:db/migration/modules/{vendor}/file`，与应用自己的迁移共同自动执行。
不要用共享根 `classpath:db/migration` 表达应用隔离；它也会扫描依赖 JAR。

## S3 直传与提交归档

启用 S3 binder 后，File 自动提供下列认证接口。原 `POST /files` 的浏览器 multipart 路径拒绝文件写入。
后端生成导出文件等用例仍可使用 `FileResourceFacade.upload`。

| 入口 | 调用方式 |
|---|---|
| `GET /files/upload-mode` | 查询当前部署的浏览器上传方式，`direct: true` 表示启用直传 |
| `POST /files/uploads` | 提交 `filename`、`contentType`、`size`，取得 `token`、`partSize`、`partCount`、`expiresAt` |
| `POST /files/uploads/{token}/grant` | 单对象模式直接调用。分片模式提供 `?partNumber=1` 等参数，片号从 1 开始 |
| `POST /files/uploads/{token}/complete` | 文件或全部分片上传完成后调用。服务端核对已写入的字节并关闭分片上传 |
| `POST /files/uploads/{token}/archive` | 用户确认提交后调用，将自己的会话排入独立文件资源归档队列。可使用同一 token 重试 |
| `GET /files/uploads/{token}` | 查询自己的会话状态、有效期和文件字节数；`ARCHIVED` 后可用 token 作为正式文件 ID |

`partSize=0` 使用一次 PUT，超过 16 MiB 的文件按 16 MiB 切片。当前单文件最大 5,000,000,000 字节。
会话有效 24 小时，每次签名最多有效 10 分钟，签名过期可在会话内重新获取。重试分片时只需重传该片。
以 `fetch(grant.url, { method: 'PUT', headers: grant.headers, body: blob, credentials: 'omit' })`
直接传送原始 Blob。分片使用 `file.slice(start, end)`，最后一片按实际剩余长度发送。

独立文件归档到 `resources/file-resource/standalone/{token}`，元数据归会话所有者，归档时无需创建业务引用。
表单提交请求可携带 `uploadTokens`。其他业务在鉴权和校验完成后，在保存业务数据的同一事务调用
`FileUploadFacade.archive(owner, token, referenceType, referenceId)`。目录类型和业务 ID 来自该用例。
提交后由 `file.upload.maintenance` 每分钟执行归档与过期清理，也可由宿主通过 Scheduler 覆盖 cron。
S3 确认临时对象缺失或大小不匹配时，会话进入 `ARCHIVE_FAILED`。临时对象清理后仍可查询失败状态，可重新上传取得新 token。
网络、权限等未确认源文件失效的错误按原退避继续重试。
宿主启用 S3 时应同时装配 Scheduler binder。

Bucket 保持私有，CORS 允许实际前端来源进行 PUT，并允许签名所需的请求头，包括 `Content-Type` 和 `If-None-Match`。
建议配置仅覆盖 `<key-prefix>/temp/` 的 S3 Lifecycle，回收崩溃遗留的未完成分片。若启用版本控制，也配置临时前缀的非当前版本过期。

## 工件与源码入口

| 工件（io.github.loadup-cloud） | 主要入口 |
| --- | --- |
| [loadup-modules-file-client](loadup-modules-file-client/pom.xml) | [FileResourceFacade](loadup-modules-file-client/src/main/java/io/github/loadup/modules/file/client/facade/FileResourceFacade.java)、[FileUploadFacade](loadup-modules-file-client/src/main/java/io/github/loadup/modules/file/client/facade/FileUploadFacade.java) |
| [loadup-modules-file-core](loadup-modules-file-core/pom.xml) | [FileResourceAutoConfiguration](loadup-modules-file-core/src/main/java/io/github/loadup/modules/file/app/autoconfigure/FileResourceAutoConfiguration.java)、[FileUploadAutoConfiguration](loadup-modules-file-core/src/main/java/io/github/loadup/modules/file/app/autoconfigure/FileUploadAutoConfiguration.java)、[FilePersistenceAutoConfiguration](loadup-modules-file-core/src/main/java/io/github/loadup/modules/file/infrastructure/autoconfigure/FilePersistenceAutoConfiguration.java) |
| [loadup-modules-file-web](loadup-modules-file-web/pom.xml) | [FileResourceController](loadup-modules-file-web/src/main/java/io/github/loadup/modules/file/web/FileResourceController.java)、[FileUploadController](loadup-modules-file-web/src/main/java/io/github/loadup/modules/file/web/FileUploadController.java) |

## Web 适配

可选的文件资源 MVC 适配。引入 `loadup-modules-file-web` 后，在 JDBC 与 DFS binder 可用时自动注册 `/api/files`。不引入 web
Maven 依赖时不装配 HTTP 接口。

#### 接口

| 方法 | 路径                      | 用途                                                |
|------|---------------------------|-----------------------------------------------------|
| GET  | `/api/files/upload-mode`  | 查询当前部署是否支持 S3 直传，响应包含 `direct`    |
| POST | `/api/files`              | 本地或数据库 binder 的 multipart 上传              |
| POST | `/api/files/list`         | JSON 分页列出自己的文件；超级管理员可指定 `ownerId` |
| POST | `/api/files/detail`       | JSON `{ "id": "..." }` 查询元数据                   |
| GET  | `/api/files/{id}/content` | 下载二进制附件                                      |
| POST | `/api/files/references`   | JSON `{ "id": "..." }` 查看业务引用                 |
| POST | `/api/files/delete`       | JSON `{ "id": "..." }` 删除无引用文件               |
| POST | `/api/files/cleanup`      | JSON `{ "limit": 100 }` 超级管理员重试待清理文件    |

JSON 接口沿用 WebMVC 统一 `{result, data}` 响应；文件内容保持二进制响应。文件读取与删除只允许文件所有者或
`ROLE_SUPER_ADMIN`。上传文件名不得含路径分隔符或控制换行。业务引用通过可信业务代码调用 `FileResourceService.attach/detach`
，Web 不提供任意关联写入入口。

S3 模式使用 [直传与归档接口](#s3-直传与提交归档)。独立文件在上传完成后通过 `POST /api/files/uploads/{token}/archive` 确认归档。

设计与依赖边界见 [ARCHITECTURE.md](ARCHITECTURE.md#web-适配)。
