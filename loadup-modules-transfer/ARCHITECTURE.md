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
文件归档时提交正式文件记录和引用。显式重试在事务内 CAS 重排队并保护输入引用。任务、文件和上传会话使用同一事务 DataSource。
扫描器按上次检查时间轮转等待归档批次，按任务状态和本次检查的源文件 ID 执行条件更新。
更换源文件时，File 归档登记或文件引用与 Transfer 更新在同一事务提交。旧源文件的扫描结果无法改变更换后的任务。

TransferExecutionHandler 通过 GuardedTaskHandler 接收当前租约。登记队列与业务写入共享事务。进度、分片和终态先锁队列并检查有效租约，再锁业务记录并比对队列 ID。显式重试和下一分片重新登记代次。旧队列不能提交新代次结果。

可恢复分片只在受保护事务执行本地写与游标更新。整文件导入一旦中断，保留源引用并交由超级管理员登记核对结论，按任务与代次审计。终态与引用释放同事务，文件传输在事务外。超过五分钟未更新且队列缺失或失败的记录由定时核对处理。
