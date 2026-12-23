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

import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Derives effective permissions and menus for a user. */
public class UserPermissionService {

    private final RoleGateway roleGateway;
    private final PermissionGateway permissionGateway;

    public UserPermissionService(RoleGateway roleGateway, PermissionGateway permissionGateway) {
        this.roleGateway = roleGateway;
        this.permissionGateway = permissionGateway;
    }

    private static final int BATCH_SIZE = 256;

    static void batches(List<String> ids, Consumer<List<String>> action) {
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            action.accept(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size())));
        }
    }

    private record RoleHierarchy(List<Role> assigned, List<Role> effective) {}

    private RoleHierarchy hierarchy(String userId) {
        var assigned = roleGateway.findByUserId(userId);
        var known = new HashMap<String, Role>();
        var visited = new HashSet<String>();
        for (Role role : assigned) {
            if (role.getId() != null) {
                known.put(role.getId(), role);
                visited.add(role.getId());
            }
        }
        var level = assigned;
        while (!level.isEmpty()) {
            var pending = new ArrayList<String>();
            for (Role role : level) {
                if (role.getId() != null
                        && role.isEnabled()
                        && role.getParentId() != null
                        && visited.add(role.getParentId())) {
                    pending.add(role.getParentId());
                }
            }
            var parents = new ArrayList<Role>();
            batches(pending, ids -> parents.addAll(roleGateway.findByIds(ids)));
            parents.forEach(parent -> known.put(parent.getId(), parent));
            level = parents;
        }

        // Fetch by level, but keep the original direct-role then ancestor precedence.
        var effective = new LinkedHashMap<String, Role>();
        for (Role role : assigned) {
            while (role != null
                    && role.getId() != null
                    && role.isEnabled()
                    && effective.putIfAbsent(role.getId(), role) == null) {
                role = known.get(role.getParentId());
            }
        }
        return new RoleHierarchy(assigned, List.copyOf(effective.values()));
    }

    List<Role> grantingRoles(String userId, String permissionId) {
        var roles = hierarchy(userId).effective();
        var granting = new HashSet<String>();
        batches(
                roles.stream().map(Role::getId).toList(),
                ids -> granting.addAll(roleGateway.findGrantingRoleIds(ids, permissionId)));
        return roles.stream().filter(role -> granting.contains(role.getId())).toList();
    }

    private Set<String> grantedIds(RoleHierarchy hierarchy) {
        var result = new LinkedHashSet<String>();
        batches(hierarchy.effective().stream().map(Role::getId).toList(), ids -> {
            var grants = roleGateway.findPermissionIdsByRoleIds(ids);
            for (String id : ids) {
                result.addAll(grants.getOrDefault(id, List.of()));
            }
        });
        return result;
    }

    public record Authorities(Set<String> roleCodes, Set<String> permissionCodes) {}

    public Authorities authorities(String userId) {
        var roles = hierarchy(userId);
        var codes = new LinkedHashSet<String>();
        for (Role role : roles.assigned()) {
            if (role.isEnabled()
                    && role.getRoleCode() != null
                    && !role.getRoleCode().isBlank()) {
                codes.add(role.getRoleCode());
            }
        }
        return new Authorities(
                codes,
                permissions(roles).stream()
                        .map(Permission::getPermissionCode)
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    public List<Permission> getUserPermissions(String userId) {
        return permissions(hierarchy(userId));
    }

    private List<Permission> permissions(RoleHierarchy roles) {
        var ids = List.copyOf(grantedIds(roles));
        var loaded = new HashMap<String, Permission>();
        batches(ids, batch -> {
            for (Permission permission : permissionGateway.findByIds(batch)) {
                if (permission.isEnabled()) {
                    loaded.put(permission.getId(), permission);
                }
            }
        });
        return ids.stream().filter(loaded::containsKey).map(loaded::get).toList();
    }

    public Set<String> grantedIds(String userId) {
        return grantedIds(hierarchy(userId));
    }

    /** Get permission codes for a user */
    public Set<String> getUserPermissionCodes(String userId) {
        return getUserPermissions(userId).stream()
                .map(Permission::getPermissionCode)
                .collect(Collectors.toSet());
    }

    /** Check if user has specific permission */
    public boolean hasPermission(String userId, String permissionCode) {
        return getUserPermissionCodes(userId).contains(permissionCode);
    }

    /** Check if user has any of the specified permissions */
    public boolean hasAnyPermission(String userId, String... permissionCodes) {
        Set<String> userPermissions = getUserPermissionCodes(userId);
        for (String code : permissionCodes) {
            if (userPermissions.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /** Check if user has all of the specified permissions */
    public boolean hasAllPermissions(String userId, String... permissionCodes) {
        Set<String> userPermissions = getUserPermissionCodes(userId);
        for (String code : permissionCodes) {
            if (!userPermissions.contains(code)) {
                return false;
            }
        }
        return true;
    }
}
