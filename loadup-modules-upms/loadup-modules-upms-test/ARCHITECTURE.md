# Loadup UPMS Test 架构

## 职责与边界

用户与权限管理的测试模块，承载模块行为和集成验证；不作为生产运行时依赖。

## Maven 依赖边界

直接依赖的外部坐标（不含测试与 provided scope）：

- `com.zaxxer:HikariCP`
- `org.postgresql:postgresql`
- `org.slf4j:slf4j-api`

## 实现入口

该模块没有 `src/main/java` 入口；依赖与资源声明以 `pom.xml` 为准。

## 分层与调用路径

Web → App → Domain Gateway → Infrastructure；认证适配连接 UPMS 凭证校验与通用 AuthServer。

```text
测试用例 → 测试配置/容器 → 被测 API 与实现 → 契约断言
```

测试模块处于依赖链末端，用真实装配验证调用路径；不向业务代码暴露新契约。

## 设计取舍

以公开契约验证组件接入；环境相关的启动与数据准备留在测试模块。

集成方式与配置示例见 [README.md](README.md)。

## 启动与数据生命周期

测试启动器只开启 Boot 自动配置，不再手动扫描 `io.github.loadup.components.database`，并沿用 UPMS 的 JDBC 自动装配。正式自动配置负责装配顺序与条件判断，真实数据库不会替换为 Mock。

本地与 CI 共用 `application.yml` 的 SQL 初始化：先重置 UPMS 测试表及 Sequence 分配元数据，再执行 UPMS 初始迁移和 Database 提供的 `db/schema/sequence_allocation.sql`。测试容器数据可清理；这些初始化脚本不得用于生产数据库。

测试使用 Database 的正式 ID 与事务装配。`UserServiceIT` 通过 `@TestifyTest` 注入 `FixtureSession`，再由 `given` 执行 `DepartmentUserFixture` 定义的计划。创建用例在服务事务开始前提交部门，查询用例在一个夹具事务内提交部门和用户。结束时按用户、部门的顺序清理，遵循 UPMS 通过应用层维护关联的建表约定。

阶段 1C 新增 UpmsAutoConfigurationTest（过滤持久化/JDBC/ORM 类，验证自定义 Gateway
独立装配与原密码匹配）、UpmsPersistenceAutoConfigurationTest（六类默认及逐项替换）。后者仅以模拟的 JDBC 验证 Bean
图，不替代真实数据库测试。TestApplication 已使用 EnableAutoConfiguration，保留原启动方式，由新增 infrastructure imports
自动发现默认实现；其 POM 已直接声明 infrastructure，无需新增重复扫描或
Import。
