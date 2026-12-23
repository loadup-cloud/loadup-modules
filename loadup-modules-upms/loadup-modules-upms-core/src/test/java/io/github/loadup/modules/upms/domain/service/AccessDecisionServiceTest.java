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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.valueobject.DataScope;
import io.github.loadup.modules.upms.domain.valueobject.ResourceAttributes;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccessDecisionServiceTest {
    private final UserGateway users = mock(UserGateway.class);
    private final RoleGateway roles = mock(RoleGateway.class);
    private final PermissionGateway permissions = mock(PermissionGateway.class);
    private final DepartmentGateway departments = mock(DepartmentGateway.class);
    private final UserPermissionService effective = new UserPermissionService(roles, permissions);
    private final AccessDecisionService service =
            new AccessDecisionService(users, roles, permissions, departments, effective);

    private static Role role(String id, String parentId, DataScope scope) {
        Role role = new Role();
        role.setId(id);
        role.setRoleCode(id);
        role.setParentId(parentId);
        role.setDataScope(scope.code());
        role.setStatus((short) 1);
        return role;
    }

    private static Permission permission(String code) {
        Permission permission = new Permission();
        permission.setId(code);
        permission.setPermissionCode(code);
        permission.setStatus((short) 1);
        return permission;
    }

    @BeforeEach
    void subject() {
        User user = new User();
        user.setId("user-1");
        user.setDeptId("dept-1");
        user.setStatus((short) 1);
        user.setAccountNonExpired(true);
        user.setAccountNonLocked(true);
        user.setCredentialsNonExpired(true);
        when(users.findById("user-1")).thenReturn(Optional.of(user));
        when(permissions.findByPermissionCode("document:read")).thenReturn(Optional.of(permission("document:read")));
    }

    @Test
    void ownerScopeRequiresBothGrantAndMatchingOwner() {
        Role role = role("role-1", null, DataScope.OWNER);
        when(roles.findByUserId("user-1")).thenReturn(List.of(role));
        when(roles.findGrantingRoleIds(List.of("role-1"), "document:read")).thenReturn(List.of("role-1"));

        assertTrue(service.decide("user-1", "document:read", new ResourceAttributes("user-1", null))
                .allowed());
        assertFalse(service.decide("user-1", "document:read", new ResourceAttributes("other", null))
                .allowed());
        assertFalse(service.decide("user-1", "document:write", new ResourceAttributes("user-1", null))
                .allowed());
    }

    @Test
    void inheritedPermissionUsesGrantingParentsScope() {
        Role child = role("child", "parent", DataScope.ALL);
        Role parent = role("parent", "child", DataScope.OWNER);
        when(roles.findByUserId("user-1")).thenReturn(List.of(child));
        when(roles.findByIds(List.of("parent"))).thenReturn(List.of(parent));
        when(roles.findGrantingRoleIds(List.of("child", "parent"), "document:read"))
                .thenReturn(List.of("parent"));

        assertFalse(service.decide("user-1", "document:read", new ResourceAttributes("other", null))
                .allowed());
        assertTrue(service.decide("user-1", "document:read", new ResourceAttributes("user-1", null))
                .allowed());
    }

    @Test
    void departmentTreeAllowsDescendantsOnly() {
        Role role = role("role-1", null, DataScope.DEPARTMENT_TREE);
        Department child = new Department();
        child.setId("dept-2");
        child.setParentId("dept-1");
        child.setStatus((short) 1);
        when(roles.findByUserId("user-1")).thenReturn(List.of(role));
        when(roles.findGrantingRoleIds(List.of("role-1"), "document:read")).thenReturn(List.of("role-1"));
        when(departments.findById("dept-2")).thenReturn(Optional.of(child));

        assertTrue(service.decide("user-1", "document:read", new ResourceAttributes(null, "dept-2"))
                .allowed());
        assertFalse(service.decide("user-1", "document:read", new ResourceAttributes(null, "other"))
                .allowed());
    }

    @Test
    void sharedParentsAndPermissionsAreLoadedOnceAndOnlyDirectRolesBecomeAuthorities() {
        var first = role("a", "parent", DataScope.ALL);
        var second = role("b", "parent", DataScope.ALL);
        var disabled = role("off", "unreachable", DataScope.ALL);
        disabled.setStatus((short) 0);
        var parent = role("parent", "stop", DataScope.ALL);
        var stop = role("stop", "unreachable", DataScope.ALL);
        stop.setStatus((short) 0);
        when(roles.findByUserId("user-1")).thenReturn(List.of(first, second, disabled));
        when(roles.findByIds(List.of("parent"))).thenReturn(List.of(parent));
        when(roles.findByIds(List.of("stop"))).thenReturn(List.of(stop));
        var ids = List.of("a", "parent", "b");
        when(roles.findPermissionIdsByRoleIds(ids))
                .thenReturn(Map.of("a", List.of("read"), "b", List.of("read"), "parent", List.of("write", "hidden")));
        var hidden = permission("hidden");
        hidden.setStatus((short) 0);
        var keys = List.of("read", "write", "hidden");
        when(permissions.findByIds(keys)).thenReturn(List.of(hidden, permission("write"), permission("read")));
        var result = effective.authorities("user-1");
        assertThat(result.roleCodes()).containsExactly("a", "b");
        assertThat(result.permissionCodes()).containsExactly("read", "write");
        verify(roles).findByUserId("user-1");
        verify(roles).findByIds(List.of("parent"));
        verify(roles).findByIds(List.of("stop"));
        verify(roles).findPermissionIdsByRoleIds(ids);
        verify(permissions).findByIds(keys);
        verifyNoMoreInteractions(roles, permissions);
    }

    @Test
    void customScopeCannotBorrowDepartmentsFromAnUnrelatedRole() {
        var ids = List.of("a", "b", "other");
        when(roles.findByUserId("user-1"))
                .thenReturn(ids.stream()
                        .map(id -> role(id, null, DataScope.CUSTOM_DEPARTMENTS))
                        .toList());
        when(roles.findGrantingRoleIds(ids, "document:read")).thenReturn(List.of("a", "b"));
        when(roles.findDepartmentIdsByRoleIds(List.of("a", "b")))
                .thenReturn(Map.of("a", List.of("dept-1"), "b", List.of("dept-2"), "other", List.of("dept-3")));
        assertThat(service.decide("user-1", "document:read", new ResourceAttributes(null, "dept-2"))
                        .grantingRoleCode())
                .isEqualTo("b");
        assertFalse(service.decide("user-1", "document:read", new ResourceAttributes(null, "dept-3"))
                .allowed());
    }

    @Test
    void capsEachBatchAndDoesNotFetchMissingParentsRepeatedly() {
        var ids = IntStream.range(0, 257).mapToObj(i -> "r" + i).toList();
        var parents = ids.stream().map(id -> "p" + id).toList();
        when(roles.findByUserId("user-1"))
                .thenReturn(ids.stream()
                        .map(id -> role(id, "p" + id, DataScope.ALL))
                        .toList());
        for (int start : List.of(0, 256)) {
            var chunk = ids.subList(start, Math.min(ids.size(), start + 256));
            when(roles.findPermissionIdsByRoleIds(chunk))
                    .thenReturn(chunk.stream().collect(Collectors.toMap(id -> id, List::of)));
            when(permissions.findByIds(chunk))
                    .thenReturn(chunk.stream()
                            .map(AccessDecisionServiceTest::permission)
                            .toList());
        }
        assertThat(effective.getUserPermissions("user-1")).hasSize(257);
        verify(roles).findByUserId("user-1");
        for (int start : List.of(0, 256)) {
            int end = Math.min(ids.size(), start + 256);
            verify(roles).findByIds(parents.subList(start, end));
            verify(roles).findPermissionIdsByRoleIds(ids.subList(start, end));
            verify(permissions).findByIds(ids.subList(start, end));
        }
        verifyNoMoreInteractions(roles, permissions);
    }
}
