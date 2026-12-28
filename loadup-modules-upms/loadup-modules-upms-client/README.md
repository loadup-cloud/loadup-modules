# Loadup Modules UPMS Client Layer

UPMS 对外 DTO、Command 与 Query 契约。

角色创建、密码修改与重置、角色和用户分页使用 record。Java 调用示例为 `RolePageQuery.builder().roleCode("ADMIN").build()`，读取字段使用 `query.roleCode()`。

## 引入

```xml
<dependency>
    <groupId>io.github.loadup-cloud</groupId>
    <artifactId>loadup-modules-upms-client</artifactId>
</dependency>
```

## 自助注册

`AuthenticationFacade.register(UserRegisterCommand)` 接收用户名、密码和可选昵称、邮箱、手机号。用户名为 3～30 位英文字母、数字或下划线，昵称最多 50 个字符，邮箱最多 100 个字符，手机号为 1 开头、第二位 3～9 的 11 位数字。密码遵循当前策略并保留首尾空白。其他字段去除首尾空白，可选空白值视为未提供，昵称默认使用用户名。

命令已改为五参数 record，删除未使用的 `captchaKey`、`captchaCode` 和 `smsCode`。调用方不指定部门、角色或验证标记。配置见 [注册策略](../README.md#自助注册)。

## 设计

内部边界、依赖与源码入口见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 接入步骤

接入 HTTP 与登录签发时引入 `loadup-modules-upms-web`；程序化使用用例引入 `loadup-modules-upms-core`。
仅共享协议或判定契约时引入本模块。

## 对外契约

- [`AccessCheckFacade`](src/main/java/io/github/loadup/modules/upms/client/facade/AccessCheckFacade.java)
- [`AuthenticationFacade`](src/main/java/io/github/loadup/modules/upms/client/facade/AuthenticationFacade.java)
- [`UserQueryFacade`](src/main/java/io/github/loadup/modules/upms/client/facade/UserQueryFacade.java)

## 密码重置

`PasswordResetFacade` 支持邮箱和短信。短信由宿主实现 [PasswordResetSmsSender](src/main/java/io/github/loadup/modules/upms/client/spi/PasswordResetSmsSender.java)。
发送器接收已验证的手机号和六位验证码，投递失败或无法确认时抛出异常，禁止记录收件人和验证码。未提供发送器时短信重置不可用。

```java
resets.sendSmsVerificationCode(mobile);
// After the user supplies the received code:
resets.resetPassword(new UserPasswordResetCommand(username, code, password, confirmation, "SMS"));
```

## 用户分页

`UserFacade.getUserById` 的两个重载都读取独立的已提交快照，外层事务尚未提交的修改不可见。需要在提交前查看本次写入结果时，请使用 `createUser` 或 `updateUser` 返回的用户详情。

列表和详情返回 `accountNonLocked` 和可空的锁定时间 `lockedTime`。`status=2` 表示临时锁定。手动锁定保留原启停状态，`accountNonLocked=false`。`canAssignRoles` 表示当前账号能否新增角色，要求账号已启用、未锁定、账号和凭据均未过期。仅在同次编辑将停用账号改为启用时，使用 `canAssignRolesWhenEnabled` 预判启用后的资格。两个字段均为只读提示，最终由后端在用户行锁内复核。保留或移除已有角色不受该资格限制。

`UserFacade.queryUsers(UserPageQuery)` 将所有非空条件按 AND 组合，字符串去除首尾空白，空白条件忽略。

| 字段 | 匹配方式 |
|---|---|
| `keyword` | 账号、昵称、真实姓名任一字段包含该文本 |
| `username`、`nickname`、`realName` | 对应字段包含该文本，`%`、`_` 按字面匹配 |
| `email`、`mobile`、`deptId` | 完整值相等，部门不包含下级 |
| `status` | 0 停用、1 启用、2 临时锁定。手动锁定由独立标记维护 |

默认第 1 页，每页 20 条，最多 100 条。支持 `createdAt`、`username`、`nickname`、`id` 和 `ASC`、`DESC`。默认按创建时间降序，主排序值相同时按 ID 同向排序，空昵称排在最后。页码超出末页时仍返回筛选后的总数。

Java 全参构造器新增首个参数 `keyword`。原来用 `username` 实现跨字段搜索的调用方请改用 `UserPageQuery.builder().keyword("张").build()`。

## 角色分页

`RoleFacade.queryRoles` 支持按 `sortOrder`、`roleName`、`roleCode` 升序或降序排列，默认按排序值升序，同值时始终按角色 ID 升序。字符串使用数据库排序规则，名称中的 `%` 和 `_` 按字面匹配。超过末页返回空集合及筛选后的总数。列表和树沿用 `RoleDTO`，其中 `permissions` 表示直接分配的权限摘要。

## 角色更新

`RoleUpdateCommand` 仅提交有变化的字段。原值来自角色详情，集合按 ID 去重比较，顺序不影响结果。冲突返回 `UPMS_ROLE_CHANGED`，整次更新回滚。

| 操作 | 提交字段 | 必需的原值 |
| --- | --- | --- |
| 启用或停用 | `status` | `expectedStatus` |
| 替换直接权限 | `permissionIds` | `expectedPermissionIds` |
| 切换数据范围 | `dataScope` | `expectedDataScope`、`expectedDepartmentIds` |
| 调整自定义部门 | `departmentIds` | `expectedDataScope`、`expectedDepartmentIds` |

例如撤销权限 B 并保留 A，提交 `{"id":"role1","expectedPermissionIds":["A","B"],"permissionIds":["A"]}`。省略授权集合保留原关联，空数组清空。离开自定义范围会清空原部门。只有自定义范围可提交非空部门集合。单独追加权限使用 `RoleFacade.assignPermissionsToRole`。

## 用户角色更新

`UserUpdateCommand.roleIds` 是目标直接角色集合，省略或为 null 则不改，空集合清空。可选的 `expectedRoleIds` 是编辑前的直接角色集合，提交角色变更时按集合比较，冲突返回 `UPMS_USER_ROLES_CHANGED`。单个角色的增删可调用 `RoleFacade.assignRoleToUser` 和 `removeRoleFromUser`。

## 部门资料与移动

`DepartmentUpdateCommand` 不再接收 `parentId`。调用 `DepartmentFacade.moveDepartment(deptId, "0")` 可将部门移到顶级。
更新时省略 `mobile`、`email` 或传 `null` 会保留原值，传 `""` 清空对应字段。

## 展示与明文 DTO

`UserDetailDTO` 的 realName/email/mobile 带 `@Masked`，用于 WebMVC 响应和诊断文本；内部服务返回的对象仍有原值。
`UserSensitiveQuery` 使用目标 ID 和枚举 `SensitiveReadPurpose`；独立 `UserSensitiveDTO` 仅由经过授权和可靠审计的 app
服务返回。明文 DTO 的 toString 不包含个人字段。
