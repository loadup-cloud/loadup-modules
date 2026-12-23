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

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.modules.upms.domain.model.Role;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence gateway for roles. */
public interface RoleGateway {

    /** Save role */
    Role save(Role role);

    /** Lock the current role and optional move target before checking edit preconditions. */
    Role lockForUpdate(String id, String parentId);

    /** Apply only supplied profile fields and maintain descendant levels on a move. */
    Role updateProfile(Role changes);

    List<String> lockPermissionIds(String roleId);

    List<String> lockDepartmentIds(String roleId);

    /** Delete role by ID */
    void deleteById(String id);

    /** Find role by ID */
    Optional<Role> findById(String id);

    /** Find role by code */
    Optional<Role> findByRoleCode(String roleCode);

    /** Load complete rows for one bounded batch of IDs. */
    List<Role> findByIds(List<String> ids);

    /** Find roles by user ID */
    List<Role> findByUserId(String userId);

    /** Read direct memberships, including disabled roles. */
    Map<String, List<String>> findRoleIdsByUserIds(List<String> userIds);

    /** Find roles by parent role ID */
    List<Role> findByParentId(String parentId);

    /** Find all roles */
    List<Role> findAll();

    /** Find enabled roles */
    List<Role> findAllEnabled();

    /** Check if role code exists */
    boolean existsByRoleCode(String roleCode);

    /** Replace direct roles under the user lock. A non-null expected set guards against stale editors. */
    void replaceUserRoles(String userId, List<String> roleIds, List<String> expectedRoleIds, String operatorId);

    /** Grant an enabled role to an active user. Existing memberships are idempotent. */
    void assignRoleToUser(String userId, String roleId, String operatorId);

    /** Remove role from user */
    void removeRoleFromUser(String userId, String roleId);

    /** Get user's role IDs */
    List<String> getUserRoleIds(String userId);

    /** Assign permissions to role (batch) */
    void assignPermissionsToRole(String roleId, List<String> permissionIds);

    /** Remove permissions from role (batch) */
    void removePermissionsFromRole(String roleId, List<String> permissionIds);

    /** Assign departments to role (for custom data scope) */
    void assignDepartmentsToRole(String roleId, List<String> departmentIds);

    /** Remove departments from role */
    void removeDepartmentsFromRole(String roleId, List<String> departmentIds);

    /** Get department IDs by role ID (for custom data scope) */
    List<String> findDepartmentIdsByRoleId(String roleId);

    enum SortField {
        NAME,
        CODE,
        DISPLAY_ORDER
    }

    record Filter(String name, String code, String parentId, Short status, SortField sort, boolean descending) {}

    PageResult<Role> search(PageQuery page, Filter filter);

    Map<String, String> findNamesByIds(List<String> roleIds);

    /** Return only the roles in this batch that directly grant the requested permission. */
    List<String> findGrantingRoleIds(List<String> roleIds, String permissionId);

    Map<String, List<String>> findPermissionIdsByRoleIds(List<String> roleIds);

    Map<String, List<String>> findDepartmentIdsByRoleIds(List<String> roleIds);

    /** Count users by role ID */
    long countUsersByRoleId(String roleId);

    List<String> listMemberIds(String roleId, String afterUserId, int limit);
}
