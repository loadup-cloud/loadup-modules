# Gotone 架构

```mermaid
flowchart LR
    Producer["业务后台任务或管理端"] --> Submit["Gotone 受理"]
    Route["已发布的 serviceCode 修订"] --> Submit
    Submit --> DB["请求、目标、Task 同事务提交"]
    DB --> Worker["各渠道 Task Handler"]
    Worker -->|IN_APP| Inbox["InboxReceiver · inbox-client"]
    Inbox --> InboxDb["Inbox · inbox_message"]
    Worker --> Accounts["系统账号选择"]
    Accounts --> External["短信、邮件、推送、Webhook"]
    Worker --> Result["投递与尝试记录"]
```

`web` 适配 HTTP 和身份鉴权，`client` 定义调用契约，`core` 实现应用逻辑、渠道集成及 JDBC 持久化。一个渠道的一个目标对应一条
Task。Inbox 写入和结果在同一事务，外部尝试在调用前登记，数据库事务之外执行传输。Task 类型分别为 `gotone.deliver.sms`、
`gotone.deliver.email`、`gotone.deliver.push`、`gotone.deliver.inbox`、`gotone.deliver.webhook`。可通过 `loadup.task.types`
覆盖每类租约及重试策略，或用 `loadup.task.task-type` 部署专用 Worker。

Framework Task 按任务类型注册五个适配器。`SmsDeliveryHandler`、`EmailDeliveryHandler`、`PushDeliveryHandler` 和
`WebhookDeliveryHandler` 复用外部投递流程，包括供应商调用、限流、超时、重试和尝试记录。Push 和 Webhook 各自处理账号匹配，Webhook
也负责解析目的地凭证。`InboxDeliveryHandler` 负责本地事务投递。外部供应商实现在
`app.integration.sms`、`app.integration.email`、`app.integration.push` 和 `app.integration.webhook` 下。

Push 按设备令牌及其账号拆成独立 Task，Webhook 按已发布的端点拆成独立 Task。Framework Task Dispatcher 每批最多同时处理
四笔投递，Push 和 Webhook Handler 可以并行执行。单笔失败、超时或重试只影响对应目标。SMS 和 Email 每个收件人使用一条 Task，
确认未受理后可以顺序尝试其他账号，任一账号受理即停止。

发布配置固定修订和渠道模板，受理时保存每个目标的渲染快照。账号凭证和启用状态按执行时解析。确认未受理的暂时失败可重试。Push 和
Webhook 限定在原目标账号，SMS 和 Email 可以重新选择账号。响应不明时记录
`UNKNOWN`。管理员可登记核对结果，只有确认失败且仍在有效期内的投递可以重试。工作者的尝试序号保护结果更新。请求查询时对账 Task
已耗尽的记录。状态明细只展示脱敏目标、失败码与供应商回执。

每次外部投递执行持有仅属于本次 `deliver` 的线程安全尝试跟踪器，不放在 Handler 字段。发送线程把每次账号启动的 `tx.execute`
包进跟踪器的同步 `start` 方法，事务提交成功返回后才登记非空 attempt；提交失败或回滚时不登记，避免回滚后复用的序号被误判为本次执行所有。
该同步锁只作用于本次执行的跟踪器，不跨执行共享；超时线程在进入事务、获取行锁前先读取一次已登记 attempt，不在持有行锁时等待 Java 锁。
等待超时或中断先置无锁取消标志（`cancel()` 不加锁），再取消 Future。超时回写先判断 `SENDING` 归属，仅在本次执行启动的同一 attempt 仍为
`SENDING` 时标记 `UNKNOWN`。若状态为 `RETRY_WAIT` 且 attempt 已偏离原始值，超时只保留原 Task 的重试信号，不再 finish/expire/start；只有
`started == 0` 且状态与 attempt 均未偏离原始 `PENDING`/`RETRY_WAIT` 时才按原语义过期或补记 `PREPARATION_TIMEOUT`，已启动后不再补记准备超时。
取消标志在行锁内以及 `start` 事务返回后、调用供应商前再次检查，避免延迟中断后继续发包、尝试后继账号或补记 deferred。任务开始前对 `SENDING` 的
`WORKER_LOST` 接管规则保持不变。该隔离依赖端口行锁。2026-12-15 在 PostgreSQL 19 隔离库执行 11 个单元测试和 7 个 `GotoneDeliveryIT` 集成用例，覆盖同键同内容并发复用、
同键不同内容拒绝、配置变更后旧快照保留及新修订渲染、Inbox 写后失败回滚、行锁竞争阻塞供应商调用、忽略中断的供应商在投递截止时间记为
`UNKNOWN/DELIVERY_DEADLINE` 且迟到 `SENT` 被忽略、失联 Worker 由下次领取记为 `UNKNOWN/WORKER_LOST` 且旧执行成功回写被忽略。
2026-12-15 在隔离 PostgreSQL 空库验证两个宿主装配：Boot `local` 使用本地 KMS/DFS，管理员登录并发布路由后由运营提交 IN_APP，
投递达到 `SENT` 且 `inbox_message` 写入 1 条；NotificationCenter 使用本地 JWKS 与 RS256 管理员/服务令牌，管理员发布路由，
SERVICE 令牌凭 `permissions` 的 `gotone:submit` 与 `gotone:status` 提交并查询至 `SENT`，`inbox_message` 写入 1 条。
2026-12-16 在同一 PostgreSQL 隔离库新增 `concurrentDispatchersClaimEachGotoneDeliveryOnce`，使用两个独立 `JdbcTaskRepository` 与 `TaskDispatcher` 实例竞争同一 Gotone 任务：首个实例持有 RUNNING 领取并阻塞在供应商调用期间，第二实例不重复领取或调用供应商，释放后仅产生一次 SENT 回执并删除队列任务，`GotoneDeliveryIT` 8 个集成用例通过。另以本地回环 `HttpServer` 对 `GotoneHttp` 执行真实传输回归，覆盖 HTTP 200/400/429/503 分类、不跟随 302、连接拒绝、响应前断开、读取超时和 1 MiB 响应上限均映射安全结果；该回归使用本地回环合成端点，不等同于真实外部供应商网络中断。仍未覆盖真实外部供应商网络中断、多进程部署下调度竞争及远程 CI。
2026-12-16 在隔离 PostgreSQL 19 空 schema 启动两个共享数据库、Local DFS 与 KMS 文件的 Boot `local` JVM（轮询 PT0.2S、batch size=1），发布本地 `IN_APP` 路由后通过管理接口提交 20 个通知请求；两个实例各自的 `loadup.task.delivery?tag=outcome:success` 均记录 10 次成功执行，20 个请求对应 20 笔 `SENT` 投递、20 条尝试与 20 条 `inbox_message`，任务队列清空。临时实例、数据库与文件已清理；该联调验证本地双 JVM 调度竞争，仍未覆盖真实外部供应商网络中断或远程 CI。

HTTP 渠道共享由 Spring 管理的传输客户端，按连接超时复用连接，以 1 MiB 为响应解析上限。
请求和投递截止时间、供应商结果分类及重试仍由渠道与投递处理器管理。

短信、Push、Webhook 和 SMTP 各自装配供应商实现。`GotoneAutoConfiguration` 收集 `GotoneProvider` 并装配投递用例，共享 HTTP 传输由主配置提供。

Gotone 保管站内信模板和投递记录。`IN_APP` Handler 以 `deliveryId` 作为幂等键调用 `inbox-client` 的 `InboxReceiver`，在同一
JDBC 事务标记 `SENT`。收件人消息副本及已读、归档状态归 Inbox 模块。 [Inbox 模块](../loadup-modules-inbox/README.md)

Gotone 使用 11 张 `gotone_` 表。渠道模板和账号设置存为文本 JSON，由应用校验，不按渠道复制表。持久化对象继承 `BaseDO`，字符串
ID 由 `IdGenerator` 生成。常规聚合插入和更新使用 Spring Data JDBC，由框架自动审计维护创建和更新时间；条件更新、行锁和手写 SQL 使用参数化 SQL，显式维护 `updated_at` 与业务时间字段。

DDL 不包含外键，仓储不使用多表 JOIN 或 PostgreSQL 专属运行时 SQL。表间引用由应用校验、唯一约束和本地事务维护。
`(source, request_key)` 唯一键竞争失败后，受理方重新读取已提交行并比较内容摘要，匹配则返回既有受理结果，否则报告冲突。生成的
Mapper 与 Framework Task 共享 Spring 管理的连接与事务。

建表 DDL 已在 MySQL 8.0 和 H2 2.4 验证可创建全部 11 张表；现有宿主使用 PostgreSQL，其他引擎的完整接入尚未验证。Gotone
需要宿主提供 Framework Task。Flyway 只建表和索引，不含服务、账号或模板种子数据；新部署由管理员创建账号并发布服务编码。审批提醒需预先发布
`approval.pending` IN_APP 配置，示例见[详细设计](DESIGN.md)。

[接入方式](README.md) · [详细设计](DESIGN.md)

应用通过 GotoneConfigurationPort、GotoneDeliveryPort 使用配置和投递数据。端口持有用例模型，JDBC Store 实现端口，自动配置负责装配。

投递和接管先锁投递行，再在同一事务内核对 Task 领取令牌和租约。每次外发登记、准备失败和超时处理都重验领取权。已发送的结果按尝试序号和 SENDING 状态条件回写。

## Web 适配

Web 模块按用途注册两个 Controller，均委托给 client Facade。

#### 服务间入口

`GotoneWebAutoConfiguration` 在 Web 开关启用时，仅当 `GotoneFacade` 存在才注册提交控制器。`GotoneSubmissionController` 基路径
`/internal/v1/gotone`，校验 JWT 的 `principal_type=SERVICE` 且 `service_id` 与 subject 一致。提交和状态路由分别要求
资源服务器 `permissions` 声明映射的 `gotone:submit` 与 `gotone:status` authority。服务身份被转为 `service:<id>` 作为请求来源。

#### 管理入口

当 `GotoneFacade` 与 `GotoneOperations` 同时存在时，自动配置还会注册 `GotoneOperationsController`。基路径 `/gotone`，类级授权要求
`ROLE_SUPER_ADMIN`。控制器提供服务路由草稿、预览和发布，账号与短信模板绑定维护，人工提交、请求详情、确认失败后的重试及不确定投递核对。

宿主的 LoadUp WebMVC 默认外部前缀为 `/api`。Web 开关为 `loadup.modules.gotone.web.enabled`
。渠道、幂等键和投递状态设计见[父级架构](ARCHITECTURE.md)。
