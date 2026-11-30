# UPMS 测试模块

验证 UPMS 应用服务、持久化网关及对外契约；不作为生产运行时依赖。数据库集成测试使用 Testify 和 Testcontainers 启动 PostgreSQL，执行 UPMS 正式建表脚本。

## 运行条件

需要 Java 25、Maven Daemon（`mvnd`）和可用的 Docker。`application.yml` 默认激活 `test` profile，`application-test.yml` 与
`application-ci.yml` 分别配置本地和 CI 环境。

## 执行测试

仓库根目录运行单元测试与集成测试：

```bash
mvnd -B -ntp -T 1 clean verify \
  -pl :loadup-framework-bom,:loadup-modules-upms-test -am
```

从相邻的 Testify 源码接入时，先在 `loadup-testify` 根目录安装新版 Starter。

```bash
mvnd -B -ntp -T 1 clean install -DskipTests
```

在 `loadup-modules` 根目录定向运行部门与用户的两个集成测试。

```bash
mvnd -B -ntp -T 1 clean verify \
  -pl :loadup-modules-upms-test -am \
  -Dskip.unit.tests=true -Dit.test=UserServiceIT \
  -Dfailsafe.failIfNoSpecifiedTests=false
```

`test` 阶段只运行 Surefire 单测，`verify` 才会执行和检查 Failsafe 集成测试。报告分别位于 `target/surefire-reports` 与
`target/failsafe-reports`；Failsafe verify 失败时先查看具体用例异常。

## 部门与用户夹具

- **创建用户**。通过计划 `insert` 一个启用的部门，并 `reserve` 本例专属用户名。框架提交后调用真实的 `UserService.createUser`。断言返回的部门 ID、部门名称，以及实际落库的用户 ID、部门归属、状态和邮箱。
- **查询用户**。通过包含两个 `insert` 的计划在一个事务中先插入部门、再插入用户。查询真实 `UserService.getUserById` 并断言返回的部门信息。夹具用 `id + dept_id` 演示复合定位。
- 两条用例用独立标识和 Testify 生命周期管理数据。创建时用户 ID 由服务生成，框架按用例用户名清理。查询时框架用复合键清理用户，随后清理部门。

## 数据准备与装配

- `TestApplication` 使用 `@SpringBootConfiguration` + `@EnableAutoConfiguration`，由正式自动配置提供服务、Gateway、Converter、Mapper
  和 Database 能力。
- 公共 `application.yml` 先执行 `schema-test.sql`，再执行 UPMS 初始迁移和 Database 组件提供的 Sequence 建表 SQL。本地及 CI 共用初始化顺序。
- `schema-test.sql` 仅重置测试数据库，包含清理旧 Sequence 表；真实消费工程仍应通过迁移管理 Sequence。

分层与用例边界见 [ARCHITECTURE.md](ARCHITECTURE.md)。

阶段 1C 新增 UpmsAutoConfigurationTest（过滤持久化/JDBC/ORM 类，验证自定义 Gateway
独立装配与原密码匹配）、UpmsPersistenceAutoConfigurationTest（六类默认及逐项替换）。后者仅以模拟的 JDBC 验证 Bean
图，不替代真实数据库测试。TestApplication 已使用 EnableAutoConfiguration，保留原启动方式，由新增 infrastructure imports
自动发现默认实现；其 POM 已直接声明 infrastructure，无需新增重复扫描或
Import。
