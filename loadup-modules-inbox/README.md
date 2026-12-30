# Inbox 站内收件箱

Inbox 保存当前用户收到的站内信，提供分页查询、未读计数、标记已读和归档。实际收到的标题、正文和跳转地址在入箱时固定。

| Maven 坐标                    | 职责                                                                                |
|-------------------------------|-------------------------------------------------------------------------------------|
| `loadup-modules-inbox-client` | `InboxReceiver` 幂等接收已渲染消息，`InboxFacade` 管理收件人的查询和状态。          |
| `loadup-modules-inbox-core`   | 通过 Database 组件持久化。使用显式 SQL 读写收件箱和归档状态。 |
| `loadup-modules-inbox-web`    | 通过 `/api/inbox` 处理收件人请求。收件人 ID 取自登录身份。                          |

三个 JAR 由 `loadup-modules-bom` 管理，groupId 为 `io.github.loadup-cloud`。宿主接入 `inbox-web` 并将
`classpath:db/migration/modules/{vendor}/inbox` 加入 Flyway，在新 schema 中初始化 `inbox_message`，同时提供 Database
组件所需的序列分配表。Inbox 模块开关为 `loadup.modules.inbox.enabled`，Web 开关为 `loadup.modules.inbox.web.enabled`。

Gotone 的 `IN_APP` 任务传入收件人 ID、渲染内容和稳定的 `deliveryId`。Inbox 以 `(recipient_id, request_key)`
去重，重复调用保留首次入箱内容。宿主将两个模块装配在同一个应用中，使用同一个 PostgreSQL DataSource 和 JDBC 事务管理器。入箱和标记
`SENT` 一起提交或回滚。

| 用户操作     | POST 路径                 |
|--------------|---------------------------|
| 查询消息     | `/api/inbox/list`         |
| 查询未读数   | `/api/inbox/unread-count` |
| 标记一条已读 | `/api/inbox/read`         |
| 标记全部已读 | `/api/inbox/read-all`     |
| 归档一条消息 | `/api/inbox/archive`      |

[Gotone 投递说明](../loadup-modules-gotone/README.md)

## 工件与源码入口

| 工件（io.github.loadup-cloud） | 主要入口 |
| --- | --- |
| [loadup-modules-inbox-client](loadup-modules-inbox-client/pom.xml) | [InboxFacade](loadup-modules-inbox-client/src/main/java/io/github/loadup/modules/inbox/client/facade/InboxFacade.java)、[InboxReceiver](loadup-modules-inbox-client/src/main/java/io/github/loadup/modules/inbox/client/facade/InboxReceiver.java) |
| [loadup-modules-inbox-core](loadup-modules-inbox-core/pom.xml) | [InboxAutoConfiguration](loadup-modules-inbox-core/src/main/java/io/github/loadup/modules/inbox/app/InboxAutoConfiguration.java)、[InboxPersistenceAutoConfiguration](loadup-modules-inbox-core/src/main/java/io/github/loadup/modules/inbox/infrastructure/InboxPersistenceAutoConfiguration.java) |
| [loadup-modules-inbox-web](loadup-modules-inbox-web/pom.xml) | [InboxController](loadup-modules-inbox-web/src/main/java/io/github/loadup/modules/inbox/web/InboxController.java) |

## Web 适配

`loadup-modules-inbox-web` 提供认证用户的收件箱 API，Maven 坐标为 `io.github.loadup-cloud:loadup-modules-inbox-web`。宿主同时引入 core、LoadUp WebMVC、授权组件和 Servlet Web。

`InboxController` 路由基路径是 `/inbox`，提供 `POST /list`、`/unread-count`、`/read`、`/read-all` 和 `/archive`。控制器从认证的 `LoadUpUser` 获取 userId，客户端不能指定其他收件人。默认 WebMVC 外部路径为 `/api/inbox`。通过 `loadup.modules.inbox.web.enabled=false` 可关闭 Web 自动配置。

自动配置条件、消息所有权和 Gotone 投递衔接见[Inbox 架构](ARCHITECTURE.md)。
