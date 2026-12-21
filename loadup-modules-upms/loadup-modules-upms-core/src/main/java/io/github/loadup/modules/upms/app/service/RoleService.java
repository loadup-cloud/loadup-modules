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
package io.github.loadup.modules.upms.app.service;

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.client.command.RoleCreateCommand;
import io.github.loadup.modules.upms.client.command.RoleUpdateCommand;
import io.github.loadup.modules.upms.client.dto.RoleDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.RoleFacade;
import io.github.loadup.modules.upms.client.query.RolePageQuery;
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.valueobject.DataScope;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Role management facade backed by upms domain services. */
@Service
public class RoleService implements RoleFacade {
    private static final int READ_BATCH_SIZE = 256;
    private final UpmsDTOConverter dtoConverter;

    private final RoleGateway roleGateway;
    private final PermissionGateway permissionGateway;
    private final DepartmentGateway departmentGateway;

    public RoleService(
            RoleGateway roleGateway,
            PermissionGateway permissionGateway,
            DepartmentGateway departmentGateway,
            UpmsDTOConverter dtoConverter) {
        this.dtoConverter = dtoConverter;
        this.roleGateway = roleGateway;
        this.permissionGateway = permissionGateway;
        this.departmentGateway = departmentGateway;
    }

    @Override
    public List<String> listMemberIds(String roleId, String afterUserId, int limit) {
        if (roleId == null || roleId.isBlank() || limit < 1 || limit > 100) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        if (roleGateway.findById(roleId).filter(Role::isEnabled).isEmpty()) {
            return List.of();
        }
        return roleGateway.listMemberIds(roleId, afterUserId, limit);
    }

    /** Create role */
    @Transactional
    public RoleDTO createRole(RoleCreateCommand command) {
        // Validate role code uniqueness
        if (roleGateway.existsByRoleCode(command.getRoleCode())) {
            throw new CommonException(UpmsResultCodeEnum.ROLE_CODE_ALREADY_EXISTS);
        }

        validateStatus(command.getStatus());
        validateScope(command.getDataScope());
        if (command.getDataScope() != DataScope.CUSTOM_DEPARTMENTS.code()
                && command.getDepartmentIds() != null
                && !command.getDepartmentIds().isEmpty()) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }

        // Create role entity
        Role role = new Role();
        role.setRoleName(command.getRoleName());
        role.setRoleCode(command.getRoleCode());
        role.setParentId(command.getParentId());
        role.setDataScope(command.getDataScope());
        role.setSortOrder(command.getSortOrder());
        role.setStatus(command.getStatus() != null ? command.getStatus() : (short) 1);
        role.setRemark(command.getRemark());
        role.setCreatedBy(command.getCreatedBy());

        role = roleGateway.save(role);

        // Assign permissions
        if (command.getPermissionIds() != null && !command.getPermissionIds().isEmpty()) {
            validatePermissions(command.getPermissionIds());
            roleGateway.assignPermissionsToRole(role.getId(), command.getPermissionIds());
        }

        // Assign departments (for custom data scope)
        if (command.getDataScope() == DataScope.CUSTOM_DEPARTMENTS.code()
                && command.getDepartmentIds() != null
                && !command.getDepartmentIds().isEmpty()) {
            validateDepartments(command.getDepartmentIds());
            roleGateway.assignDepartmentsToRole(role.getId(), command.getDepartmentIds());
        }

        return convertToDTO(role);
    }

    /** Update role */
    @Transactional
    public RoleDTO updateRole(RoleUpdateCommand command) {
        if (command.getId() == null || command.getId().isBlank()) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        var current = roleGateway.lockForUpdate(command.getId(), command.getParentId());
        validateStatus(command.getStatus());
        if (command.getStatus() != null && !current.getStatus().equals(command.getExpectedStatus())) {
            throw new CommonException(UpmsResultCodeEnum.ROLE_CHANGED);
        }
        var changes = new Role();
        changes.setId(current.getId());
        changes.setRoleName(command.getRoleName());
        changes.setSortOrder(command.getSortOrder());
        changes.setRemark(command.getRemark());
        changes.setStatus(command.getStatus());
        changes.setUpdatedBy(command.getUpdatedBy());
        if (command.getParentId() != null && !command.getParentId().equals(current.getParentId())) {
            changes.setParentId(command.getParentId());
        }
        if (command.getDataScope() != null) {
            validateScope(command.getDataScope());
            changes.setDataScope(command.getDataScope());
        }
        var role = roleGateway.updateProfile(changes);
        if (command.getPermissionIds() != null) {
            var delta = difference(
                    roleGateway.lockPermissionIds(role.getId()),
                    command.getExpectedPermissionIds(),
                    command.getPermissionIds());
            if (!delta.added().isEmpty()) {
                roleGateway.assignPermissionsToRole(role.getId(), delta.added());
            }
            if (!delta.removed().isEmpty()) {
                roleGateway.removePermissionsFromRole(role.getId(), delta.removed());
            }
        }
        if (command.getDataScope() != null || command.getDepartmentIds() != null) {
            updateDepartments(current, role, command);
        }
        return convertToDTO(role);
    }

    /** Delete role */
    @Transactional
    public void deleteRole(String id) {
        roleGateway.deleteById(id);
    }

    /** Get role by ID */
    public RoleDTO getRoleById(String id) {
        Role role = roleGateway.findById(id).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.ROLE_NOT_FOUND));
        return convertToDTO(role);
    }

    /** Query roles with pagination */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageDTO<RoleDTO> queryRoles(RolePageQuery query) {
        if (query.getSortOrder() != null
                && !query.getSortOrder().equalsIgnoreCase("ASC")
                && !query.getSortOrder().equalsIgnoreCase("DESC")) {
            throw new CommonException(UpmsResultCodeEnum.UNSUPPORTED_SORT_DIRECTION);
        }
        var pagination = query.pagination();
        var sort = switch (query.getSortBy() == null ? "sortOrder" : query.getSortBy()) {
            case "roleName" -> RoleGateway.SortField.NAME;
            case "roleCode" -> RoleGateway.SortField.CODE;
            case "sortOrder" -> RoleGateway.SortField.DISPLAY_ORDER;
            default -> throw new CommonException(UpmsResultCodeEnum.UNSUPPORTED_ROLE_SORT_FIELD);
        };
        var filter = new RoleGateway.Filter(
                query.getRoleName(),
                query.getRoleCode(),
                query.getParentId(),
                query.getStatus(),
                sort,
                "DESC".equalsIgnoreCase(query.getSortOrder()));
        var page = roleGateway.search(pagination, filter);
        return PageDTO.of(assemble(page.records()), page.total(), page.page(), page.size());
    }

    /** Get role tree (hierarchy) */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<RoleDTO> getRoleTree() {
        var roles = assemble(roleGateway.findAll());
        var byId = roles.stream().collect(Collectors.toMap(RoleDTO::getId, Function.identity()));
        List<RoleDTO> roots = new ArrayList<>();
        for (RoleDTO role : roles) {
            RoleDTO parent = byId.get(role.getParentId());
            if (parent == null) {
                roots.add(role);
            } else {
                if (parent.getChildren() == null) {
                    parent.setChildren(new ArrayList<>());
                }
                parent.getChildren().add(role);
            }
        }
        return roots;
    }

    /** Assign role to user */
    @Transactional
    public void assignRoleToUser(String roleId, String userId) {
        roleGateway.assignRoleToUser(userId, roleId, "0");
    }

    /** Remove role from user */
    @Transactional
    public void removeRoleFromUser(String roleId, String userId) {
        roleGateway.removeRoleFromUser(userId, roleId);
    }

    /** Assign permissions to role */
    @Transactional
    public void assignPermissionsToRole(String roleId, List<String> permissionIds) {
        roleGateway.findById(roleId).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.ROLE_NOT_FOUND));

        for (String permissionId : permissionIds) {
            permissionGateway
                    .findById(permissionId)
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));
        }

        roleGateway.assignPermissionsToRole(roleId, permissionIds);
    }

    private List<RoleDTO> assemble(List<Role> roles) {
        if (roles.isEmpty()) {
            return List.of();
        }
        var names = roles.stream().collect(Collectors.toMap(Role::getId, Role::getRoleName));
        var missingParents = roles.stream()
                .map(Role::getParentId)
                .filter(Objects::nonNull)
                .filter(id -> !names.containsKey(id))
                .distinct()
                .toList();
        batches(missingParents, ids -> names.putAll(roleGateway.findNamesByIds(ids)));

        Map<String, List<String>> grants = new HashMap<>();
        Map<String, List<String>> departments = new HashMap<>();
        batches(roles.stream().map(Role::getId).toList(), ids -> {
            grants.putAll(roleGateway.findPermissionIdsByRoleIds(ids));
            departments.putAll(roleGateway.findDepartmentIdsByRoleIds(ids));
        });

        var permissionIds =
                grants.values().stream().flatMap(List::stream).distinct().toList();
        Map<String, Permission> permissions = new HashMap<>();
        batches(permissionIds, ids -> {
            for (var permission : permissionGateway.findSummariesByIds(ids)) {
                permissions.put(permission.getId(), permission);
            }
        });
        return roles.stream()
                .map(role -> {
                    var summaries = grants.getOrDefault(role.getId(), List.of()).stream()
                            .map(permissions::get)
                            .filter(Objects::nonNull)
                            .map(dtoConverter::toPermissionSummary)
                            .toList();
                    return dtoConverter.toRole(
                            role,
                            names.get(role.getParentId()),
                            summaries,
                            departments.getOrDefault(role.getId(), List.of()));
                })
                .toList();
    }

    private static void batches(List<String> ids, Consumer<List<String>> action) {
        for (int start = 0; start < ids.size(); start += READ_BATCH_SIZE) {
            action.accept(ids.subList(start, Math.min(start + READ_BATCH_SIZE, ids.size())));
        }
    }

    /** Convert Role entity to RoleDTO */
    private RoleDTO convertToDTO(Role role) {
        var permissions = permissionGateway.findByRoleId(role.getId()).stream()
                .map(dtoConverter::toPermissionSummary)
                .toList();
        var departments = roleGateway.findDepartmentIdsByRoleId(role.getId());
        String parentName = role.getParentId() == null
                ? null
                : roleGateway
                        .findById(role.getParentId())
                        .map(Role::getRoleName)
                        .orElse(null);
        return dtoConverter.toRole(role, parentName, permissions, departments);
    }

    private void validatePermissions(List<String> permissionIds) {
        for (String permissionId : permissionIds) {
            Permission permission = permissionGateway
                    .findById(permissionId)
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_DOES_NOT_EXIST));
            if (!permission.isEnabled()) {
                throw new CommonException(UpmsResultCodeEnum.PERMISSION_IS_DISABLED);
            }
        }
    }

    private void validateDepartments(List<String> departmentIds) {
        for (String departmentId : departmentIds) {
            if (departmentGateway
                    .findById(departmentId)
                    .filter(d -> d.isEnabled())
                    .isEmpty()) {
                throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_DOES_NOT_EXIST_OR_IS_DISABLED);
            }
        }
    }

    private void validateScope(Short scope) {
        if (DataScope.fromCode(scope).isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.UNKNOWN_DATA_SCOPE);
        }
    }

    private void updateDepartments(Role current, Role role, RoleUpdateCommand command) {
        if (!current.getDataScope().equals(command.getExpectedDataScope())) {
            throw new CommonException(UpmsResultCodeEnum.ROLE_CHANGED);
        }
        boolean custom = role.getDataScope() == DataScope.CUSTOM_DEPARTMENTS.code();
        var target = command.getDepartmentIds();
        if (!custom && target != null && !target.isEmpty()) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        if (custom && target == null && current.getDataScope().equals(role.getDataScope())) {
            return;
        }
        var delta = difference(
                roleGateway.lockDepartmentIds(role.getId()),
                command.getExpectedDepartmentIds(),
                target == null ? List.of() : target);
        if (!delta.added().isEmpty()) {
            roleGateway.assignDepartmentsToRole(role.getId(), delta.added());
        }
        if (!delta.removed().isEmpty()) {
            roleGateway.removeDepartmentsFromRole(role.getId(), delta.removed());
        }
    }

    private record Difference(List<String> added, List<String> removed) {}

    private static Difference difference(List<String> current, List<String> expected, List<String> target) {
        var previous = new TreeSet<>(current);
        if (expected == null || !previous.equals(idSet(expected))) {
            throw new CommonException(UpmsResultCodeEnum.ROLE_CHANGED);
        }
        var added = idSet(target);
        var removed = new TreeSet<>(previous);
        removed.removeAll(added);
        added.removeAll(previous);
        return new Difference(List.copyOf(added), List.copyOf(removed));
    }

    private static Set<String> idSet(List<String> ids) {
        if (ids == null || ids.stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        return new TreeSet<>(ids);
    }

    private static void validateStatus(Short status) {
        if (status != null && status != 0 && status != 1) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
    }
}
