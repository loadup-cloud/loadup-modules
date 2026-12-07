# Transfer 架构

## 分层与职责

TransferTaskService 管理业务任务、文件引用、进度和结果；TransferTaskProcessor 实现 Scheduler ScheduledTask（名称
transfer.scan），只调用 service 的有界队列扫描。文件操作复用 FileResourceFacade，持久化通过 TransferGateway 和 Spring JDBC。

## 事务与执行

```mermaid
stateDiagram-v2
    [*] --> QUEUED: 提交已有文件导入或导出
    [*] --> WAITING_SOURCE: 提交直传源文件
    WAITING_SOURCE --> QUEUED: 确认源文件已归档
    WAITING_SOURCE --> SOURCE_FAILED: 确认源文件无法归档
    SOURCE_FAILED --> WAITING_SOURCE: 更换为新的直传源
    SOURCE_FAILED --> QUEUED: 更换为已有文件
    QUEUED --> RUNNING: 扫描器条件领取
    RUNNING --> SUCCEEDED: 保存处理结果
    RUNNING --> FAILED: 执行失败并完成清理
    FAILED --> QUEUED: 显式重试
    SUCCEEDED --> [*]
```

已有文件导入在同一数据库事务内建立源文件引用并创建任务。直传导入在同一事务内登记 File 归档意图并插入 WAITING_SOURCE，
文件归档时提交正式文件记录和引用。显式重试在事务内 CAS 重排队并保护输入引用。任务、文件和上传会话使用同一事务 DataSource。
扫描器按上次检查时间轮转等待归档批次，按任务状态和本次检查的源文件 ID 执行条件更新。
更换源文件时，File 归档登记或文件引用与 Transfer 更新在同一事务提交。旧源文件的扫描结果无法改变更换后的任务。

Scheduler 本地或 PowerJob binder 触发 transfer.scan，读取本部署有界候选 ID，使用
QUEUED → RUNNING 条件更新抢占。RUNNING 不属于可领取条件，重复投递不会并发再次执行同一任务。扫描单个失败不阻断后续项，失败项保留
FAILED 等待人工重试，业务失败由持久化状态供运维观测，扫描正常结束不保证每个业务项成功。

输入输出依旧有界；业务处理器按 taskId 保证副作用幂等。源文件解引用和任务终态在同一短事务提交。文件字节传输在事务外执行，失败路径只在确认任务未发布结果后尝试清理本次上传的输出。

Worker 崩溃后 RUNNING 任务仍需要租约/对账和显式恢复；未以放开 RUNNING 抢占换取自动重放。业务失败、PowerJob 扫描实例失败、管理
Client 请求超时是不同状态，不做模糊翻译。

## 验证

TransferDispatchTest 验证有界扫描、失败隔离和抢占失败跳过；TransferClaimIT 用真实 PostgreSQL 和两个并发虚拟线程验证仅一个领取成功，以及
FAILED 重排队和 SUCCEEDED 不可领取；执行结果应以目标环境的定向测试和部署验收记录为准。

## 迁移版本顺序

真实空库验收发现 file/transfer 的 BaseDO 补字段脚本原先使用 12 位版本号，数值早于 14 位建表版本。已改为 V20261010000101 和
V20261010000103，确保先建表后补字段。不对已部署库自动修复或重写 flyway_schema_history；已执行旧版迁移的消费工程升级前需单独核对历史。

当前 PostgreSQL 配置需独立运行验收。并发条件更新仅一个成功，RUNNING/SUCCEEDED 不再领取，FAILED
仅显式重排队；QUEUED 的重复重试不重新建立源文件引用。

队列候选查询对 Mapper 返回 null 或空列表统一返回空集合，不在空队列上触发空指针；非空候选保留查询顺序与批量上限。
