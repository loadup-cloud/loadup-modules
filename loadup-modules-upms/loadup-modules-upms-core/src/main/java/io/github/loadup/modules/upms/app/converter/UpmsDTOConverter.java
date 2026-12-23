/*
 * Copyright (C) 2025-2026 LoadUp Cloud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.loadup.modules.upms.app.converter;

import io.github.loadup.components.runtime.mapping.LoadUpMapStructConfig;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.command.UserLoginCommand;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.dto.AccessDecisionDTO;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.dto.DepartmentDTO;
import io.github.loadup.modules.upms.client.dto.LoginEntryDTO;
import io.github.loadup.modules.upms.client.dto.PermissionDTO;
import io.github.loadup.modules.upms.client.dto.RoleDTO;
import io.github.loadup.modules.upms.client.dto.SecurityOverviewDTO;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.LoginLog;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.model.UserOAuthBinding;
import io.github.loadup.modules.upms.domain.valueobject.AccessDecision;
import java.time.LocalDateTime;
import java.util.List;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** Maps upms domain models to client DTOs. */
@Mapper(config = LoadUpMapStructConfig.class)
public interface UpmsDTOConverter {
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "username", source = "command.username")
    @Mapping(target = "password", source = "command.password")
    @Mapping(target = "nickname", source = "command.nickname", defaultExpression = "java(command.username())")
    @Mapping(target = "email", source = "command.email")
    @Mapping(target = "mobile", source = "command.mobile")
    @Mapping(target = "deptId", source = "departmentId")
    @Mapping(target = "createdBy", constant = "0")
    @Mapping(target = "roleIds", source = "roleIds")
    UserCreateCommand toRegistration(UserRegisterCommand command, String departmentId, List<String> roleIds);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "username", source = "profile.username")
    @Mapping(target = "password", source = "profile.password")
    @Mapping(target = "nickname", source = "profile.nickname")
    @Mapping(target = "email", source = "profile.email")
    @Mapping(target = "mobile", source = "profile.mobile")
    @Mapping(target = "avatar", source = "avatar")
    @Mapping(target = "deptId", source = "departmentId")
    @Mapping(target = "createdBy", constant = "0")
    @Mapping(target = "roleIds", source = "roleIds")
    UserCreateCommand toOAuthRegistration(
            UserRegisterCommand profile, String avatar, String departmentId, List<String> roleIds);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "userId", source = "user.id")
    @Mapping(target = "provider", source = "provider")
    @Mapping(target = "openId", source = "openId")
    @Mapping(target = "unionId", source = "unionId")
    @Mapping(target = "nickname", source = "user.nickname")
    @Mapping(target = "avatar", source = "user.avatar")
    @Mapping(target = "accessToken", source = "token.accessToken")
    @Mapping(target = "refreshToken", source = "token.refreshToken")
    @Mapping(target = "expiresAt", source = "expiresAt")
    @Mapping(target = "boundAt", source = "boundAt")
    UserOAuthBinding toOAuthBinding(
            User user,
            String provider,
            String openId,
            String unionId,
            OAuthToken token,
            LocalDateTime boundAt,
            LocalDateTime expiresAt);

    @Mapping(target = "userId", source = "user.id")
    @Mapping(target = "avatar", source = "avatar")
    @Mapping(target = "attributes", ignore = true)
    AuthenticatedUserDTO toOAuthLogin(User user, String avatar, boolean newUser);

    @Mapping(target = "extra", ignore = true)
    LoginCredentials toCredentials(UserLoginCommand command);

    @Mapping(target = "accountNonLocked", source = "user.accountNonLocked")
    @Mapping(target = "lockedTime", source = "user.lockedTime")
    @Mapping(target = "canAssignRoles", source = "user.active")
    @Mapping(target = "canAssignRolesWhenEnabled", source = "user.eligibleWhenEnabled")
    @Mapping(target = "deptName", source = "departmentName")
    @Mapping(target = "roles", source = "roles")
    UserDetailDTO toUser(User user, String departmentName, List<RoleDTO> roles);

    @Mapping(target = "parentRoleName", source = "parentName")
    @Mapping(target = "permissions", source = "permissions")
    @Mapping(target = "departmentIds", source = "departments")
    @Mapping(target = "children", ignore = true)
    RoleDTO toRole(Role role, String parentName, List<PermissionDTO> permissions, List<String> departments);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "id", source = "id")
    @Mapping(target = "roleName", source = "roleName")
    @Mapping(target = "roleCode", source = "roleCode")
    @Mapping(target = "dataScope", source = "dataScope")
    @Mapping(target = "status", source = "status")
    RoleDTO toRoleSummary(Role role);

    @Mapping(target = "children", ignore = true)
    PermissionDTO toPermission(Permission permission);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "id", source = "id")
    @Mapping(target = "permissionName", source = "permissionName")
    @Mapping(target = "permissionCode", source = "permissionCode")
    @Mapping(target = "permissionType", source = "permissionType")
    PermissionDTO toPermissionSummary(Permission permission);

    @Mapping(target = "leaderUserName", source = "leaderName")
    @Mapping(target = "children", ignore = true)
    DepartmentDTO toDepartment(Department department, String leaderName);

    @Mapping(target = "userId", source = "id")
    @Mapping(target = "accountNonLocked", expression = "java(Boolean.TRUE.equals(user.getAccountNonLocked()))")
    @Mapping(target = "loginFailCount", defaultValue = "0")
    @Mapping(target = "passwordUpdatedAt", source = "passwordUpdateTime")
    @Mapping(target = "lastLoginAt", source = "lastLoginTime")
    SecurityOverviewDTO toSecurityOverview(User user);

    @Mapping(target = "loginAt", source = "loginTime")
    LoginEntryDTO toLoginEntry(LoginLog log);

    AccessDecisionDTO toAccessDecision(AccessDecision decision);
}
