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
package io.github.loadup.modules.upms.domain.gateway;

import io.github.loadup.modules.upms.domain.model.Permission;
import java.util.List;
import java.util.Optional;

/** Persistence gateway for permissions. */
public interface PermissionGateway {

    /** Save permission */
    Permission save(Permission permission);

    /** Lock the current row and optional move target in ID order until the edit commits. */
    Permission lockForUpdate(String id, String parentId);

    /** Persist the merged locked row, including deliberately cleared nullable fields. Validate ancestry under lock. */
    Permission update(Permission permission);

    /** Lock the target and check for children with a current read before deleting. */
    void deleteById(String id);

    /** Find permission by ID */
    Optional<Permission> findById(String id);

    /** Find permission by code */
    Optional<Permission> findByPermissionCode(String permissionCode);

    /** Load complete rows for one bounded batch of IDs. */
    List<Permission> findByIds(List<String> ids);

    /** Find permissions by role ID */
    List<Permission> findByRoleId(String roleId);

    /** Only the id, name, code and type used by a direct role grant. */
    List<Permission> findSummariesByIds(List<String> ids);

    /** Find permissions by parent ID */
    List<Permission> findByParentId(String parentId);

    /** Find permissions by type */
    List<Permission> findByPermissionType(Short permissionType);

    /** Find all permissions */
    List<Permission> findAll();

    /** Find enabled permissions */
    List<Permission> findAllEnabled();

    /** Find menu permissions */
    List<Permission> findMenuPermissions();

    /** Check if permission code exists */
    boolean existsByPermissionCode(String permissionCode);
}
