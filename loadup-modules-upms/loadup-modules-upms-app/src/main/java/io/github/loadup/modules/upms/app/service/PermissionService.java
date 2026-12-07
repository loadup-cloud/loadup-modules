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

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.client.command.PermissionCreateCommand;
import io.github.loadup.modules.upms.client.command.PermissionUpdateCommand;
import io.github.loadup.modules.upms.client.dto.PermissionDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.PermissionFacade;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.service.UserPermissionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Permission management facade backed by upms domain services. */
@Service
public class PermissionService implements PermissionFacade {
    private final UpmsDTOConverter dtoConverter;

    private final PermissionGateway permissionGateway;
    private final UserPermissionService userPermissionService;

    public PermissionService(
            PermissionGateway permissionGateway,
            UserPermissionService userPermissionService,
            UpmsDTOConverter dtoConverter) {
        this.dtoConverter = dtoConverter;
        this.permissionGateway = permissionGateway;
        this.userPermissionService = userPermissionService;
    }

    @Transactional
    public PermissionDTO createPermission(PermissionCreateCommand command) {
        if (permissionGateway.existsByPermissionCode(command.getPermissionCode())) {
            throw new CommonException(UpmsResultCodeEnum.PERMISSION_CODE_ALREADY_EXISTS);
        }

        validateParent(null, command.getParentId());

        Permission permission = new Permission();
        permission.setParentId(command.getParentId());
        permission.setPermissionName(command.getPermissionName());
        permission.setPermissionCode(command.getPermissionCode());
        permission.setPermissionType(command.getPermissionType());
        permission.setResourcePath(command.getResourcePath());
        permission.setHttpMethod(command.getHttpMethod());
        permission.setIcon(command.getIcon());
        permission.setComponentPath(command.getComponentPath());
        permission.setSortOrder(command.getSortOrder());
        permission.setVisible(command.isVisible() == null || command.isVisible());
        permission.setStatus(command.getStatus() != null ? command.getStatus() : (short) 1);
        permission.setDeleted(false);
        permission.setRemark(command.getRemark());
        permission.setCreatedBy(command.getCreatedBy());

        permission = permissionGateway.save(permission);
        return convertToDTO(permission);
    }

    @Transactional
    public PermissionDTO updatePermission(PermissionUpdateCommand command) {
        Permission permission = permissionGateway
                .findById(command.getId())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));

        if (command.getParentId() != null) {
            validateParent(command.getId(), command.getParentId());
        }

        if (command.getParentId() != null) {
            permission.setParentId(command.getParentId());
        }
        if (command.getPermissionName() != null) {
            permission.setPermissionName(command.getPermissionName());
        }
        if (command.getPermissionType() != null) {
            permission.setPermissionType(command.getPermissionType());
        }
        if (command.getResourcePath() != null) {
            permission.setResourcePath(command.getResourcePath().isBlank() ? null : command.getResourcePath());
        }
        if (command.getHttpMethod() != null) {
            permission.setHttpMethod(command.getHttpMethod().isBlank() ? null : command.getHttpMethod());
        }
        if (command.getIcon() != null) {
            permission.setIcon(command.getIcon().isBlank() ? null : command.getIcon());
        }
        if (command.getComponentPath() != null) {
            permission.setComponentPath(command.getComponentPath().isBlank() ? null : command.getComponentPath());
        }
        if (command.getSortOrder() != null) {
            permission.setSortOrder(command.getSortOrder());
        }
        if (command.isVisible() != null) {
            permission.setVisible(command.isVisible());
        }
        if (command.getStatus() != null) {
            permission.setStatus(command.getStatus());
        }
        if (command.getRemark() != null) {
            permission.setRemark(command.getRemark());
        }

        permission.setUpdatedBy(command.getUpdatedBy());

        permission = permissionGateway.update(permission);
        return convertToDTO(permission);
    }

    @Transactional
    public void deletePermission(String id) {
        permissionGateway.findById(id).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));

        List<Permission> children = permissionGateway.findByParentId(id);
        if (!children.isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.PERMISSION_CONTAINS_CHILD_PERMISSIONS);
        }

        permissionGateway.deleteById(id);
    }

    public PermissionDTO getPermissionById(String id) {
        Permission permission = permissionGateway
                .findById(id)
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));
        return convertToDTO(permission);
    }

    public List<PermissionDTO> getPermissionTree() {
        List<Permission> allPermissions = permissionGateway.findAll();
        return buildPermissionTree(allPermissions, null);
    }

    public List<PermissionDTO> getPermissionsByType(Short permissionType) {
        List<Permission> permissions = permissionGateway.findByPermissionType(permissionType);
        return permissions.stream().map(this::convertToDTO).collect(Collectors.toList());
    }

    public List<PermissionDTO> getUserPermissions(String userId) {
        List<Permission> permissions = userPermissionService.getUserPermissions(userId);
        return permissions.stream().map(this::convertToDTO).collect(Collectors.toList());
    }

    public List<PermissionDTO> getUserMenuTree(String userId) {
        List<Permission> granted = userPermissionService.getUserMenuPermissions(userId);
        if (granted.isEmpty()) {
            return List.of();
        }

        var visible = permissionGateway.findByPermissionType((short) 1).stream()
                .filter(Permission::isEnabled)
                .filter(permission -> Boolean.TRUE.equals(permission.getVisible()))
                .collect(Collectors.toMap(Permission::getId, permission -> permission));
        Set<String> included = granted.stream().map(Permission::getId).collect(Collectors.toSet());
        for (Permission permission : granted) {
            Permission parent = visible.get(permission.getParentId());
            // An ungranted container can display granted children, but a page requires its own grant.
            while (parent != null
                    && (parent.getResourcePath() == null
                            || parent.getResourcePath().isBlank())
                    && included.add(parent.getId())) {
                parent = visible.get(parent.getParentId());
            }
        }

        List<Permission> menuPermissions = visible.values().stream()
                .filter(permission -> included.contains(permission.getId()))
                .toList();
        return buildPermissionTree(menuPermissions, null);
    }

    private PermissionDTO convertToDTO(Permission permission) {
        return dtoConverter.toPermission(permission);
    }

    private List<PermissionDTO> buildPermissionTree(List<Permission> allPermissions, String parentId) {
        List<PermissionDTO> tree = new ArrayList<>();
        for (Permission permission : allPermissions) {
            if (parentId == null
                            && (permission.getParentId() == null
                                    || permission.getParentId().equals("0"))
                    || parentId != null && parentId.equals(permission.getParentId())) {
                PermissionDTO dto = convertToDTO(permission);
                List<PermissionDTO> children = buildPermissionTree(allPermissions, permission.getId());
                if (!children.isEmpty()) {
                    dto.setChildren(children);
                }
                tree.add(dto);
            }
        }
        tree.sort(Comparator.comparingInt(
                        (PermissionDTO permission) -> permission.getSortOrder() == null ? 0 : permission.getSortOrder())
                .thenComparing(PermissionDTO::getPermissionCode));
        return tree;
    }

    private void validateParent(String permissionId, String parentId) {
        Set<String> visited = new HashSet<>();
        String current = parentId;
        while (current != null && !"0".equals(current)) {
            if (current.equals(permissionId) || !visited.add(current)) {
                throw new CommonException(UpmsResultCodeEnum.PERMISSION_HIERARCHY_CONTAINS_A_CYCLE);
            }
            String parentPermissionId = current;
            Permission parent = permissionGateway
                    .findById(parentPermissionId)
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PARENT_PERMISSION_DOES_NOT_EXIST));
            current = parent.getParentId();
        }
    }
}
