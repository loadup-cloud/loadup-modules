# Loadup Modules UPMS Client Layer

UPMS 对外 DTO、Command 与 Query 契约。

## 引入

```xml
<dependency>
    <groupId>io.github.loadup-cloud</groupId>
    <artifactId>loadup-modules-upms-client</artifactId>
</dependency>
```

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

## 用户角色更新

`UserUpdateCommand.roleIds` 是目标直接角色集合，省略或为 null 则不改，空集合清空。可选的 `expectedRoleIds` 是编辑前的直接角色集合，提交角色变更时按集合比较，冲突返回 `UPMS_USER_ROLES_CHANGED`。单个角色的增删可调用 `RoleFacade.assignRoleToUser` 和 `removeRoleFromUser`。

## 部门资料与移动

`DepartmentUpdateCommand` 不再接收 `parentId`。调用 `DepartmentFacade.moveDepartment(deptId, "0")` 可将部门移到顶级。
更新时省略 `mobile`、`email` 或传 `null` 会保留原值，传 `""` 清空对应字段。

## 展示与明文 DTO

`UserDetailDTO` 的 realName/email/mobile 带 `@Masked`，用于 WebMVC 响应和诊断文本；内部服务返回的对象仍有原值。
`UserSensitiveQuery` 使用目标 ID 和枚举 `SensitiveReadPurpose`；独立 `UserSensitiveDTO` 仅由经过授权和可靠审计的 app
服务返回。明文 DTO 的 toString 不包含个人字段。
