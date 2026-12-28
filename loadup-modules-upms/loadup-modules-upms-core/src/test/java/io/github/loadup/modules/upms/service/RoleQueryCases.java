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
package io.github.loadup.modules.upms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.service.RoleService;
import io.github.loadup.modules.upms.client.dto.RoleDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.query.RolePageQuery;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

abstract class RoleQueryCases {
    @Autowired
    RoleService roles;

    @Test
    void literalSearchAndStablePagingReturnOnlyDirectBindings(FixtureSession db) {
        var parent = role(db, null, "Parent", 1);
        var a = role(db, parent, "Group%_A", 1);
        var b = role(db, parent, "Group%_B", 1);
        role(db, parent, "GroupXXA", 1);
        role(db, parent, "Group%_C", 0);
        var permission = permission(db, a);
        var department = department(db, a);
        var query = RolePageQuery.builder()
                .roleName("%_")
                .parentId(parent)
                .status((short) 1)
                .sortOrder("DESC")
                .size(1);
        var first = roles.queryRoles(query.build());
        assertThat(first.getPageInfo().totalCount()).isEqualTo(2L);
        assertThat(first.getPageInfo().pageSize()).isEqualTo(1L);
        query.page(2);
        var second = roles.queryRoles(query.build());
        var left = first.getData().iterator().next();
        var right = second.getData().iterator().next();
        assertThat(left.getId()).isLessThan(right.getId());
        assertThat(List.of(left.getId(), right.getId())).containsExactlyInAnyOrder(a, b);
        var bound = a.equals(left.getId()) ? left : right;
        var empty = a.equals(left.getId()) ? right : left;
        assertThat(bound.getParentRoleName()).isEqualTo("Parent");
        assertThat(bound.getDepartmentIds()).containsExactly(department);
        assertThat(bound.getPermissions()).singleElement().satisfies(item -> {
            assertThat(item.getId()).isEqualTo(permission);
            assertThat(item.getPermissionName()).isEqualTo("Read");
            assertThat(item.getPermissionCode()).isEqualTo(permission);
            assertThat(item.getPermissionType()).isEqualTo((short) 3);
        });
        assertThat(empty.getPermissions()).isEmpty();
        assertThat(empty.getDepartmentIds()).isEmpty();
        query.page(3);
        var beyond = roles.queryRoles(query.build());
        assertThat(beyond.getData()).isEmpty();
        assertThat(beyond.getPageInfo().totalCount()).isEqualTo(2L);
        query.page(1);
        query.sortBy("roleName");
        assertThat(roles.queryRoles(query.build()).getData())
                .extracting(RoleDTO::getId)
                .containsExactly(b);
        query.roleCode(a);
        query.sortBy("roleCode");
        assertThat(roles.queryRoles(query.build()).getData())
                .extracting(RoleDTO::getId)
                .containsExactly(a);
        query.sortBy("unsupported");
        assertThatThrownBy(() -> roles.queryRoles(query.build()))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.UNSUPPORTED_ROLE_SORT_FIELD));
    }

    private static String role(FixtureSession db, String parent, String name, int status) {
        var now = LocalDateTime.now();
        return db.given(
                id -> {
                    Map<String, Object> fields = new HashMap<>(Map.of(
                            "role_name",
                            name,
                            "role_code",
                            id,
                            "status",
                            status,
                            "data_scope",
                            2,
                            "created_at",
                            now,
                            "updated_at",
                            now));
                    if (parent != null) {
                        fields.put("parent_role_id", parent);
                        fields.put("role_level", 2);
                    }
                    return FixturePlan.of(id, FixturePlan.insert(RowKey.of("upms_role", "id", id), fields));
                },
                UUID.randomUUID().toString());
    }

    private static String permission(FixtureSession db, String role) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_permission", "id", id),
                                Map.of(
                                        "permission_name",
                                        "Read",
                                        "permission_code",
                                        id,
                                        "permission_type",
                                        3,
                                        "status",
                                        0,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.insert(
                                RowKey.of("upms_role_permission", "id", id),
                                Map.of("role_id", role, "permission_id", id, "created_at", now, "updated_at", now))),
                UUID.randomUUID().toString());
    }

    private static String department(FixtureSession db, String role) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_department", "id", id),
                                Map.of("dept_name", "Sales", "dept_code", id, "created_at", now, "updated_at", now)),
                        FixturePlan.insert(
                                RowKey.of("upms_role_department", "id", id),
                                Map.of("role_id", role, "dept_id", id, "created_at", now, "updated_at", now))),
                UUID.randomUUID().toString());
    }
}
