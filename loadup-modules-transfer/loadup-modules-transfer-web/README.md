# Import / Export Tasks Web

引入 `loadup-modules-transfer-web` 后，在任务服务可用时注册 `/api/transfer-tasks/**`。所有端点需要登录；普通用户只能查询和重试自己的任务，管理员可用
`ownerId` 查询指定用户的列表。设置 `Maven *-web dependency: false` 可关闭 HTTP 端点。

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

设计见 [ARCHITECTURE.md](ARCHITECTURE.md)。
