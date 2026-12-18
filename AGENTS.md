# LoadUp Modules

在 LoadUp 工作区内先读[共享约定](../AGENTS.md)。按[模块架构](ARCHITECTURE.md)和实际消费方式划分工件。

- client 放公开契约与消费方 SPI，core 内分 domain/app/infrastructure，可选 web 仅负责 MVC 与登录签发适配。UPMS 的默认 Gateway 由 UpmsPersistenceAutoConfiguration 注册，先于仅扫描 app 的 UpmsAutoConfiguration；authserver 适配位于 web 内的独立包与自动配置。配置归 `loadup.modules.<module>.*`，Web 由依赖启用。核对移除 web 后核心用例仍可装配。对外工件同步聚合 POM、Modules BOM 和接入文档，驱动和数据库扩展由宿主选择。
- 业务表不用外键或跨表 JOIN。由应用组合查询，以约束、事务和显式校验保持关系。SQL 覆盖两种方言，测试数据独立于应用迁移。同一实体按类型或渠道区分配置，独立生命周期才拆表。稳定可查询字段用列，可变配置或快照用 JSON，由所属模块校验。
- UPMS 新密码入口共享 @ValidPassword 和 PasswordPolicy，编码前验证至少 8 个 Unicode 码点、至多 72 个 UTF-8 字节。登录不追溯新密码策略。验证码创建时间须初始化。Audit Controller 与 Facade 共用 AuditPageQuery。
- Transfer 正常领取仅允许 QUEUED → RUNNING，失败重排显式触发，失联恢复依赖租约和对账。Gotone 多渠道路由归 Notification，外部投递与本地状态分开验收。
