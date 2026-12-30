# Transfer 架构

## 分层与职责

TransferTaskService 管理业务任务、文件引用、进度和结果；TransferReconciliationService 实现 Scheduler ScheduledTask（名称
transfer.reconcile），检查归档与失联任务。文件操作复用 FileResourceFacade，持久化通过 TransferGateway 和 Spring JDBC。

## 事务与执行

```mermaid
stateDiagram-v2
    [*] --> QUEUED: 提交已有文件导入或导出
    [*] --> WAITING_SOURCE: 提交直传源文件
    WAITING_SOURCE --> QUEUED: 确认源文件已归档
    WAITING_SOURCE --> SOURCE_FAILED: 确认源文件无法归档
    SOURCE_FAILED --> WAITING_SOURCE: 更换为新的直传源
    SOURCE_FAILED --> QUEUED: 更换为已有文件
    QUEUED --> RUNNING: Task 条件领取
    RUNNING --> SUCCEEDED: 保存处理结果
    RUNNING --> FAILED: 执行失败并完成清理
    RUNNING --> REVIEW_REQUIRED: 副作用待核对
    REVIEW_REQUIRED --> FAILED: 确认可重试
    REVIEW_REQUIRED --> SUCCEEDED: 确认已完成
    RUNNING --> QUEUED: 原子提交下一分片
    FAILED --> QUEUED: 显式重试
    SUCCEEDED --> [*]
```

已有文件导入在同一数据库事务内建立源文件引用并创建任务。直传导入在同一事务内登记 File 归档意图并插入 WAITING_SOURCE，
文件归档时提交正式文件记录和引用。显式重试在事务内 CAS 重排队并保护输入引用。重试使用已查得的任务 ID 构造队列业务键、载荷并绑定执行代次。任务、文件和上传会话使用同一事务 DataSource。
扫描器按上次检查时间轮转等待归档批次，按任务状态和本次检查的源文件 ID 执行条件更新。
更换源文件时，File 归档登记或文件引用与 Transfer 更新在同一事务提交。旧源文件的扫描结果无法改变更换后的任务。

TransferExecutionHandler 通过 GuardedTaskHandler 接收当前租约。登记队列与业务写入共享事务。每次领取先 `guard.lock()`，再锁定业务行，校验
`queue_task_id` 与当前租约一致且状态为 `QUEUED`/`RUNNING`；不满足时幂等退出，不产生任何业务写入。领取成功（`start` 领取新代次，或
`resumeChunk` 接管中断的分片执行）会自增 `execution_epoch`，并以领取时的 `(id, queue_task_id, execution_generation, execution_epoch,
RUNNING)` 作为本次不可变执行身份，与任务一并进入后续流程。

Worker 路径的进度、分片游标、成功、失败和 review 等后续写入必须先 `guard.lock()` 再锁定业务行，并同时按原 `id`、`queue_task_id`、
`execution_generation`、`execution_epoch` 与领取时状态做条件更新：运行写入要求 `RUNNING`，review 允许领取时的 `QUEUED` 或
`RUNNING`。身份失配或影响行数不为 1 时抛任务状态冲突异常，`succeed` 沿用原有的“任务不再运行”异常；旧 worker 不得继续写进度、提交分片、
登记终态、清理结果文件或发起 review。分片在本地写之前与写之后各复核一次身份。`resumeChunk` 仅在同一队列、同一代次且仍为 `RUNNING` 的原
epoch 上接管并再次自增 epoch，旧 epoch 的写入随即全部失效。review 允许 `queue_task_id` 为空以处理租约失联；显式重试和下一分片重新登记
代次，旧队列不能提交新代次结果。

可恢复分片只在受保护事务执行本地写与游标更新。整文件导入一旦中断，保留源引用并交由超级管理员登记核对结论，按任务与代次审计。终态与引用释放同事务，文件传输在事务外。超过五分钟未更新且队列缺失或失败的记录由定时核对处理；定时核对不持有任务租约 guard，只重新锁定业务行：队列仍存活时仅刷新核对时间，否则在行仍与快照一致时标记 review。

## 保护条件与未验证范围

- Worker 的保护条件依赖数据库行锁与条件更新：领取、进度、分片提交和终态写入均在事务内先锁队列再锁业务行，所有写入都携带领取时的执行身份；定时核对不持有 guard，不属于该写入路径。
- 2026-12-15 在隔离 Testcontainers 数据库执行共享契约用例：PostgreSQL 19 与 MySQL 8.0 各 6 个
  `TransferClaimCases` 集成用例和模块 25 个单元测试通过，覆盖登记回滚、并发领取唯一性、领取后崩溃核对、分片提交后 ACK
  丢失与旧队列重放、旧 Worker 晚到、归档失败与更换源文件、重试耗尽、越权核对拒绝及管理员核对审计。
- 2026-12-15 在 Boot `local` profile 使用隔离 PostgreSQL 空库、真实 Local DFS、File 与 UPMS 完成 HTTP 联调：导出和导入执行成功且结果可下载，导入源文件引用在运行期间存在并在完成后释放、文件可删除；非管理员无法查看或下载他人任务与结果文件，也无法调用核对接口；管理员可查看非管理员任务。临时实例、数据库与文件已清理。
- 2026-12-15 在隔离 PostgreSQL 19 Testcontainers 执行 `TransferProcessIT`：独立 worker JVM 对 1 MiB 源文件按 256 KiB 分片处理，首片提交后强制终止阻塞第二片事务的进程；租约自然过期后第二 JVM 以新 claim token、`attempts=2` 接管同一队列任务，`resumeChunk` 递增 epoch 并从已提交游标恢复，最终 4 片标记唯一且摘要一致，队列任务删除。该用例使用受控下载桩与 JDBC 标记表，未覆盖真实 DFS 大文件传输、Admin 页面端到端操作及多 Pod 调度竞争。
- 2026-12-16 在 Boot `local` profile 隔离 PostgreSQL 19、Local DFS 与 Admin 开发服务器完成端到端联调：Admin 登录后提交 `demo-csv-export`，下一轮 Task 扫描后任务成功（2/2，执行代次 1），详情显示结果文件，结果 API 与页面下载返回 45 字节 CSV；任务类型筛选“导入”后列表仅显示导入任务。通过 multipart 上传 3,145,737 字节 CSV（本地实例显式放宽 Spring multipart 上限，默认 1MB 会拒绝），提交 `demo-csv-import` 后成功处理 125,829/125,829，下载 27 字节报告为 `accepted,rejected` / `125829,0`；源文件与结果均落盘 Local DFS，源文件引用完成后释放。临时实例、数据库与文件已清理。该联调未点击人工核对/重试按钮，也未覆盖真实 S3 DFS、跨主机 DFS 大文件网络传输或多 Pod 调度竞争。
- 2026-12-16 在同一 Boot `local` profile 隔离环境（Task 轮询 PT2S、`transfer.execute` max-attempts=1）完成 Admin 人工核对与重试联调：上传表头错误的 CSV 提交 `demo-csv-import` 后任务进入 `REVIEW_REQUIRED`（代次 1）；Admin 详情填写核对证据并点击“确认失败”后任务变为 `FAILED`，`transfer_review` 记录代次 1、操作人、证据与 `FAILED` 结论；点击“重试任务”后任务重新排队并执行至代次 2（epoch 2，新队列任务），再次进入 `REVIEW_REQUIRED`；填写证据并点击“确认完成”后任务变为 `SUCCEEDED`，`transfer_review` 记录代次 2 与 `SUCCEEDED` 结论。临时实例、数据库与文件已清理；该联调仍未覆盖真实 S3 DFS、跨主机 DFS 大文件网络传输或多 Pod 调度竞争。
- 2026-12-16 在隔离 PostgreSQL 19 空 schema 启动两个 Boot `local` JVM（共享数据库/schema、Local DFS 与 KMS 文件，轮询 PT0.2S、batch size=1），经 Admin API 提交 20 个 `demo-csv-export` 任务；两个实例各自的 `/actuator/metrics/loadup.task.delivery?tag=outcome:success` 均记录 10 次成功执行，最终 20 个 `transfer_task` 全部 `SUCCEEDED`、各自拥有独立 `result_file_id`，`loadup_task` 队列清空。临时实例、数据库与文件已清理；该联调验证本地双 JVM 宿主竞争，不是多 Pod/跨节点调度或故障接管验证。
- 2026-12-16 在隔离 PostgreSQL 19 空 schema 与 Local DFS/KMS 完成宿主级租约失效接管与 fencing 联调：Boot A 处理 167,772,172 字节 `demo-csv-import` 进入 `RUNNING`（代次 1、epoch 1）后冻结进程，租约 PT3S 过期后 Boot B 接管并将任务置为 `REVIEW_REQUIRED`（消息 `Previous worker interrupted during file processing`，`result_file_id` 为空，`loadup_task` 清空，B 的成功投递指标为 1）；恢复 A 后旧执行因状态冲突被拒绝，A 记录 `lease_lost`，任务仍为 `REVIEW_REQUIRED`、`file_resource` 仍只有 1 条且无结果文件写入。临时实例、数据库与文件已清理；该验证是单机双 JVM 共享数据库与 Local DFS，未覆盖多 Pod/跨节点调度、真实 S3/跨主机 DFS 或网络分区。
- 2026-12-16 在本地 OrbStack 单节点 Kubernetes 临时命名空间部署两个 Boot Pod（共享独立 PostgreSQL 19 实例与 schema、Local DFS hostPath 与 KMS 文件），通过各自 Pod port-forward 提交 20 个 `demo-csv-export`；两个 Pod 各自的 `loadup.task.delivery?tag=outcome:success` 均记录 10 次成功，20 个任务全部 `SUCCEEDED`、各自拥有独立 `result_file_id`、`loadup_task` 清空，结果文件经两个 Pod 下载均返回 HTTP 200 与 45 字节。`local` profile 固定监听 `127.0.0.1`，Pod 就绪探针访问 Pod IP 失败，本次未验证 Kubernetes Service/Ingress、Pod IP 就绪探针或跨节点调度；临时命名空间、镜像、数据与文件已清理。
- 2026-12-16 在同一本地 OrbStack 单节点 Kubernetes 环境以 `--server.address=0.0.0.0` 覆盖监听地址重新验证双 Boot Pod：两个 Pod 的 `/actuator/health` Pod IP 就绪探针均通过，`loadup-boot` Service Endpoints 同时包含两个 Pod IP；经 Service port-forward 登录并提交 20 个 `demo-csv-export`，两个 Pod 的 `loadup.task.delivery?tag=outcome:success` 均记录 10 次成功，20 个任务全部 `SUCCEEDED`、20 个独立 `result_file_id`、`loadup_task` 清空，结果文件经 Service 与两个 Pod 下载均返回 HTTP 200 与 45 字节。临时命名空间、镜像、数据与文件已清理；该验证仍为单节点本地 Kubernetes，未覆盖 Ingress、跨节点调度或真实 S3/跨主机 DFS。
- 2026-12-16 在本地 OrbStack 单节点 Kubernetes 临时命名空间部署单个 Boot Pod（共享隔离 PostgreSQL 19 实例与 schema、Local DFS hostPath 与 KMS 文件），并在现有 `loadup-pay` Gateway `https` 监听（主名 `cashier.k8s.orb.local`）上新增仅匹配健康检查、登录、Transfer 任务与文件下载路径的临时 HTTPRoute 及跨命名空间 ReferenceGrant（`Accepted`/`ResolvedRefs` 均为 True）。经 Gateway 校验本地 CA 实测：`/actuator/health` 返回 200/`UP`，管理员登录返回 200，提交 `demo-csv-export` 后任务 `SUCCEEDED`（代次 1，2/2），结果文件经 Gateway 下载返回 HTTP 200 与 45 字节；临时路由、命名空间、Pod、镜像与数据已清理。该验证仍为单节点本地 Kubernetes 环境，未覆盖跨节点/生产 Ingress、外部负载均衡或真实 S3/跨主机 DFS。

## Web 适配

`TransferTaskController` 是 `TransferTaskService` 的可选 MVC 入口。自动配置仅在任务服务与文件资源可用时创建
Controller。业务处理器由应用注册，不在 Web 模块内解析格式或访问数据库。

部署由固定配置与入口 Header 校验确定，所有者来自已验证的 `LoadUpUser.userId`
。提交时不接受调用方指定所有者；查询和重试在服务层再次校验任务所有权。管理员查询列表可选指定用户，但结果文件下载仍由文件资源模块授权。

Web 层返回任务状态与文件 ID，不直接串流输出。浏览器按任务 ID 轮询状态，成功后再调用结果和文件下载接口，避免长连接承载导入导出工作。

接入见 [README.md](README.md#web-适配)。
