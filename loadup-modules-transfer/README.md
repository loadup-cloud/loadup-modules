# Import / Export Tasks

面向后台业务的一次性导入导出任务：保存任务状态与进度，由 Framework Task 持久化队列领取并执行处理器，并通过文件资源模块保存导入源文件和导出结果。框架不定义业务表的导入规则；消费工程实现
`TransferHandler`。

## 引入

```xml
<dependency><groupId>io.github.loadup-cloud</groupId><artifactId>loadup-modules-transfer-core</artifactId></dependency>
<dependency><groupId>io.github.loadup-cloud</groupId><artifactId>loadup-components-dfs-binder-local</artifactId></dependency>
```

模块编译依赖 `loadup-modules-file-client` 、Task 和 Scheduler API。宿主装配 `FileResourceFacade`，默认实现由 `loadup-modules-file-core` 提供。使用和 File 相同的 `DataSource`，Flyway 执行
`V20261003000002__create_transfer_task.sql`。导入源文件应先由文件资源模块上传。`loadup.modules.transfer.enabled: false`
可关闭自动装配；HTTP 端点由 `loadup-modules-transfer-web` 单独提供。多节点部署须配置共享 DFS binder，并选择一个 Scheduler
binder；本地 @Scheduled 不需要独立 Server。

## 处理器

注册一个 Spring `TransferHandler` bean，指定唯一的 `kind()`（`IMPORT`/`EXPORT`）和 `key()`。
`process(context, input, output)` 读取导入流或写入导出流，并调用 `context.report(processed,total)`
更新进度。导入处理器可向输出流写校验/错误报告；导出处理器必须输出结果文件。`outputFilename()` 与 `outputContentType()`
用于结果文件元数据。

处理器应按 `context.taskId()` 实现业务写入幂等。任务默认不自动重试，但失败后用户可显式重试，作业故障恢复也可能重放同一任务。不要把单个文件内容或敏感数据塞入任务参数；
`options` 最多 30 项，每项值不超过 1000 字符，实际文件保存在 DFS。

## 服务 API

`TransferTaskService.submit(ownerId, kind, handlerKey, sourceFileId, options)` 创建任务并排队。`get` 与 `list`
按租户和所有者查询；`retry` 可重发 `QUEUED` 或重试 `FAILED` 任务。结果的 `resultFileId`
可交给文件资源模块下载。导入源文件在处理期间被任务引用，完成或失败后释放。未知处理器、无权访问的源文件及超限文件会被拒绝。

启用 S3 直传后，导入也可通过六参数 `submit` 提交 `sourceUploadToken`。新文件先上传到 `temp/`，任务提交时仅能指定
`sourceFileId` 或 `sourceUploadToken` 之一。后者进入 `WAITING_SOURCE`，文件归档到 `resources/transfer-task/{taskId}/{token}`
后才进入执行队列。File 自动归档时创建源文件引用。源文件确认无法归档时，任务进入 `SOURCE_FAILED`。
调用 `retry` 时提供一个新的 `sourceFileId` 或 `sourceUploadToken` 即可恢复同一任务，保留任务 ID、处理器与参数。
Admin 的任务详情提供「更换源文件并重试」。导出仍由服务端生成结果。

默认输入限制 20 MiB、输出限制 100 MiB；分别配置 `loadup.modules.transfer.max-input-bytes`、
`loadup.modules.transfer.max-output-bytes`。输出先写入工作节点的临时文件，随后上传 DFS；临时目录需有足够空间。结果文件的留存由业务应用管理。

本地启动器的 `demo-csv-import` 只校验简单 `value,label` CSV 并生成报告，不写业务表；`demo-csv-export` 生成示例
CSV。接入业务表时替换为自己的处理器。

HTTP 用法见 [Web 适配](#web-适配)，一致性设计见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 导出字段脱敏

MVC 注解不会处理 CSV、Excel 或文件下载。业务 handler 生成文件时逐字段调用 `Masking.mask(value, MaskType)`，消费工程引入
`loadup-commons-masking`。开发启动器的 `demo-csv-export` 演示导出已脱敏 mobile 列。

首版没有通用明文导出开关。若业务确需明文，必须在提交和后台执行时校验租户、授权范围及有效用户状态，并可靠审计；不要把请求中的管理员标记或
ThreadLocal 传播到任务来绕过校验。

## 模块选择

本目录的 Maven 坐标 `loadup-modules-transfer` 为聚合 POM。业务接入选择具体 jar，版本由根 BOM 管理：

| 子模块                                               | 用途                                                                                  |
|------------------------------------------------------|---------------------------------------------------------------------------------------|
| `client` | 对外 DTO、请求契约；不依赖 Spring 或持久化实现                                        |
| `core`     | 领域模型、用例服务、DTO 映射、默认 Spring JDBC Gateway 与 Flyway 迁移；程序化接入入口 |
| [`web`](#web-适配)       | 可选 Spring MVC 适配；自动引入 core                                                   |

`TransferTaskService` 现在位于 `io.github.loadup.modules.transfer.app.service`；公开结果位于
`io.github.loadup.modules.transfer.client.dto`。领域 Gateway 不引用客户端 DTO，也不引用数据库或 Spring API。HTTP
适配使用客户端契约，接口路径及 JSON 字段保持一致。

配置统一归入 `loadup.modules.transfer`：

```yaml
loadup:
  modules:
    transfer:
      enabled: true
      web:
        enabled: true
```

仅引入 core 时不注册 Controller；通过是否引入 web 依赖选择 HTTP 暴露，关闭模块 enabled 开关同时停止默认应用与持久化 Bean
装配。配置开关不控制 Flyway 对已在 classpath 上的脚本执行。不要在已有数据库重复复制迁移脚本。

## 调度配置

Transfer 注册名为 `transfer.reconcile` 的任务。应用安装所需的 Scheduler binder，并在统一配置中指定扫描频率。

```yaml
loadup:
  scheduler:
    binder-type: local
    tasks:
      - name: transfer.reconcile
        cron: "0 * * * * *"
```

PowerJob 部署使用 `binder-type: powerjob` 和相同的任务配置。任务由 PowerJob binder 同步。直传导入同时依赖 File 的
`file.upload.maintenance`。未启用 File 归档或 Transfer 扫描时，直传任务可能停留在 `WAITING_SOURCE`。

每轮按 dispatch-batch-size 分批检查归档和失联记录。宿主启用 loadup.task.enabled，加载 framework/{vendor}/task 并绑定 taskTablePrefix。transfer.execute 执行业务任务，transfer.reconcile 不负责正常投递。

整文件处理器在租约内完成。导入中断或执行结果未知时进入 REVIEW_REQUIRED。超级管理员在核对原始证据后调用 POST /api/transfer-tasks/review，提交 id、generation、evidence 和 completed。失败确认前须确保旧处理器已停止且可以安全重试。未产出结果文件的导出不可人工确认成功。

长导入实现 ChunkedImportHandler。prepare 按检查点读取有界数据，返回下一游标和短事务写操作。末批游标为 null。写操作只允许同数据源本地写入，不能发起外部请求、异步写或独立提交。业务去重键使用任务、输入版本和稳定行号。

## Flyway 迁移目录

正式迁移位于 `db/migration/modules/{vendor}/transfer/`。消费应用在
`spring.flyway.locations` 中显式加入 `classpath:db/migration/modules/{vendor}/transfer`，与应用自己的迁移共同自动执行。
不要用共享根 `classpath:db/migration` 表达应用隔离；它也会扫描依赖 JAR。
Transfer 依赖 File 业务模块，消费应用还需加入 `classpath:db/migration/modules/{vendor}/file`。

## 工件与源码入口

| 工件（io.github.loadup-cloud） | 主要入口 |
| --- | --- |
| [loadup-modules-transfer-client](loadup-modules-transfer-client/pom.xml) | [TransferTaskFacade](loadup-modules-transfer-client/src/main/java/io/github/loadup/modules/transfer/client/facade/TransferTaskFacade.java) |
| [loadup-modules-transfer-core](loadup-modules-transfer-core/pom.xml) | [TransferAutoConfiguration](loadup-modules-transfer-core/src/main/java/io/github/loadup/modules/transfer/app/autoconfigure/TransferAutoConfiguration.java)、[TransferPersistenceAutoConfiguration](loadup-modules-transfer-core/src/main/java/io/github/loadup/modules/transfer/infrastructure/autoconfigure/TransferPersistenceAutoConfiguration.java) |
| [loadup-modules-transfer-web](loadup-modules-transfer-web/pom.xml) | [TransferTaskController](loadup-modules-transfer-web/src/main/java/io/github/loadup/modules/transfer/web/TransferTaskController.java) |

## Web 适配

引入 `loadup-modules-transfer-web` 后，在任务服务可用时注册 `/api/transfer-tasks/**`。所有端点需要登录；普通用户只能查询和重试自己的任务，管理员可用
`ownerId` 查询指定用户的列表。只使用 Java 接口时，宿主可省略 web 工件。

| 方法 | 路径                          | 用途                                                            |
|------|-------------------------------|-----------------------------------------------------------------|
| GET  | `/api/transfer-tasks/import-settings` | 查询 S3 直传可用性 `directUpload` 和导入上限 `maxInputBytes` |
| POST | `/api/transfer-tasks/imports` | 传 `handlerKey`、`options`，并在 `sourceFileId` 和 `sourceUploadToken` 中选择一个 |
| POST | `/api/transfer-tasks/exports` | 提交导出，传 `handlerKey`、`options`                            |
| POST | `/api/transfer-tasks/list`    | JSON 分页列表，可按 `kind`、`status` 筛选，管理员可传 `ownerId` |
| POST | `/api/transfer-tasks/detail`  | JSON `{ "id": "..." }` 查询状态与进度                           |
| POST | `/api/transfer-tasks/result`  | JSON `{ "id": "..." }` 获取结果文件 ID 和下载路径               |
| POST | `/api/transfer-tasks/retry`   | JSON `{ "id": "..." }` 重发排队任务或重试失败任务               |

已有文件导入使用正式文件 ID。直传导入先完成 File 上传会话，再提交其 token。任务在归档期间显示 `WAITING_SOURCE`，归档后自动排队。
`SOURCE_FAILED` 的任务通过 `/api/transfer-tasks/retry` 提交原任务 `id` 和一个新的 `sourceFileId` 或 `sourceUploadToken`。
结果下载继续使用 `/api/files/{resultFileId}/content`，遵循文件资源模块的权限和二进制响应。任务
JSON 响应使用全局 `{result, data}` 包装；任务失败详情不暴露处理器异常栈。

设计见 [ARCHITECTURE.md](ARCHITECTURE.md#web-适配)。
