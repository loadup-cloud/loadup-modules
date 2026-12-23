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
package io.github.loadup.modules.upms.domain.service;

import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.valueobject.AccessDecision;
import io.github.loadup.modules.upms.domain.valueobject.DataScope;
import io.github.loadup.modules.upms.domain.valueobject.ResourceAttributes;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Evaluates role-based access decisions against resource attributes. */
public class AccessDecisionService {
    private final UserGateway userGateway;
    private final UserPermissionService permissions;
    private final RoleGateway roleGateway;
    private final PermissionGateway permissionGateway;
    private final DepartmentGateway departmentGateway;

    public AccessDecisionService(
            UserGateway userGateway,
            RoleGateway roleGateway,
            PermissionGateway permissionGateway,
            DepartmentGateway departmentGateway,
            UserPermissionService permissions) {
        this.permissions = permissions;
        this.userGateway = userGateway;
        this.roleGateway = roleGateway;
        this.permissionGateway = permissionGateway;
        this.departmentGateway = departmentGateway;
    }

    public AccessDecision decide(String userId, String permissionCode, ResourceAttributes resource) {
        if (userId == null || permissionCode == null || permissionCode.isBlank() || resource == null) {
            return AccessDecision.deny("INVALID_REQUEST");
        }
        User user = userGateway.findById(userId).orElse(null);
        if (user == null || !user.isActive()) {
            return AccessDecision.deny("INACTIVE_SUBJECT");
        }

        var permission = permissionGateway
                .findByPermissionCode(permissionCode)
                .filter(Permission::isEnabled)
                .filter(value -> permissionCode.equals(value.getPermissionCode()))
                .orElse(null);
        if (permission == null) {
            return AccessDecision.deny("NO_MATCHING_GRANT");
        }
        var granting = permissions.grantingRoles(userId, permission.getId());
        var custom = new HashMap<String, List<String>>();
        if (resource.departmentId() != null) {
            var ids = granting.stream()
                    .filter(role -> Objects.equals(role.getDataScope(), DataScope.CUSTOM_DEPARTMENTS.code()))
                    .map(Role::getId)
                    .toList();
            UserPermissionService.batches(ids, batch -> custom.putAll(roleGateway.findDepartmentIdsByRoleIds(batch)));
        }
        Boolean inTree = null;
        for (Role role : granting) {
            var scope = DataScope.fromCode(role.getDataScope()).orElse(null);
            if (scope == DataScope.DEPARTMENT_TREE && inTree == null) {
                inTree = isInDepartmentTree(user.getDeptId(), resource.departmentId());
            }
            boolean matches = switch (scope) {
                case null -> false;
                case ALL -> true;
                case OWNER ->
                    resource.ownerUserId() != null && resource.ownerUserId().equals(user.getId());
                case DEPARTMENT ->
                    resource.departmentId() != null && resource.departmentId().equals(user.getDeptId());
                case CUSTOM_DEPARTMENTS ->
                    resource.departmentId() != null
                            && custom.getOrDefault(role.getId(), List.of()).contains(resource.departmentId());
                case DEPARTMENT_TREE -> Boolean.TRUE.equals(inTree);
            };
            if (matches) {
                return AccessDecision.permit(role.getRoleCode());
            }
        }
        return AccessDecision.deny("NO_MATCHING_GRANT");
    }

    private boolean isInDepartmentTree(String rootId, String resourceDeptId) {
        if (rootId == null || resourceDeptId == null) {
            return false;
        }
        Set<String> visited = new HashSet<>();
        String current = resourceDeptId;
        while (current != null && visited.add(current)) {
            if (rootId.equals(current)) {
                return true;
            }
            Department department = departmentGateway.findById(current).orElse(null);
            if (department == null || !department.isEnabled()) {
                return false;
            }
            current = department.getParentId();
        }
        return false;
    }
}
