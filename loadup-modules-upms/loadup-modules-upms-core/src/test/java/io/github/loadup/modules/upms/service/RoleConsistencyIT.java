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
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.TestApplication;
import io.github.loadup.modules.upms.app.service.RoleService;
import io.github.loadup.modules.upms.client.command.RoleUpdateCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import io.github.loadup.testify.starter.TestifyTest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@TestifyTest(classes = TestApplication.class)
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class RoleConsistencyIT {
    @Autowired
    RoleService roles;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void stalePermissionReplacementRollsBackProfileAndKeepsExistingGrantIdentity(FixtureSession db) {
        var role = role(db);
        var a = permission(db, role);
        var b = permission(db, role);
        roles.assignPermissionsToRole(role, List.of(a));
        String original = binding(role, a);
        roles.updateRole(permissions(role, List.of(a), List.of(b, a, a)));
        assertThat(binding(role, a)).isEqualTo(original);
        roles.updateRole(permissions(role, List.of(a, b), List.of(b)));
        var stale = permissions(role, List.of(a, b), List.of(a));
        stale.setRemark("stale");
        conflict(stale);
        assertThat(roles.getRoleById(role).getRemark()).isNull();
        assertThat(roles.getRoleById(role).getPermissions())
                .extracting(p -> p.getId())
                .containsExactly(b);
        conflict(permissions(role, null, List.of()));
    }

    @Test
    void disablingCustomRoleKeepsBindingsAndAllowsOnlyRemovals(FixtureSession db) {
        var role = role(db);
        var dept = department(db, role);
        var permission = permission(db, role);
        var scope = permissions(role, List.of(), List.of(permission));
        scope.setDataScope((short) 2);
        scope.setExpectedDataScope((short) 1);
        scope.setDepartmentIds(List.of(dept));
        scope.setExpectedDepartmentIds(List.of());
        roles.updateRole(scope);

        var disable = patch(role);
        disable.setStatus((short) 0);
        disable.setExpectedStatus((short) 1);
        disable.setExpectedDataScope((short) 2);
        disable.setExpectedDepartmentIds(List.of(dept));
        disable.setDepartmentIds(List.of(dept));
        var disabled = roles.updateRole(disable);
        assertThat(disabled.getStatus()).isZero();
        assertThat(disabled.getDepartmentIds()).containsExactly(dept);
        assertThat(disabled.getPermissions()).hasSize(1);
        var note = patch(role);
        note.setRemark("updated");
        assertThat(roles.updateRole(note).getStatus()).isZero();
        conflict(disable);
        var remove = permissions(role, List.of(permission), List.of());
        remove.setExpectedDataScope((short) 2);
        remove.setExpectedDepartmentIds(List.of(dept));
        remove.setDepartmentIds(List.of());
        var result = roles.updateRole(remove);
        assertThat(result.getPermissions()).isEmpty();
        assertThat(result.getDepartmentIds()).isEmpty();
        assertThatThrownBy(() -> roles.updateRole(permissions(role, List.of(), List.of(permission))))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_IS_DISABLED));
        var stale = patch(role);
        stale.setExpectedDataScope((short) 2);
        stale.setExpectedDepartmentIds(List.of(dept));
        stale.setDataScope((short) 5);
        conflict(stale);
        assertThat(roles.getRoleById(role).getDataScope()).isEqualTo((short) 2);
    }

    @Test
    void staleScopeChangeCannotDiscardANewDepartment(FixtureSession db) {
        var id = role(db);
        var a = department(db, id);
        var b = department(db, id);
        var initial = patch(id);
        initial.setExpectedDataScope((short) 1);
        initial.setDataScope((short) 2);
        initial.setExpectedDepartmentIds(List.of());
        initial.setDepartmentIds(List.of(a));
        roles.updateRole(initial);
        var add = patch(id);
        add.setExpectedDataScope((short) 2);
        add.setExpectedDepartmentIds(List.of(a));
        add.setDepartmentIds(List.of(a, b));
        roles.updateRole(add);
        var leave = patch(id);
        leave.setExpectedDataScope((short) 2);
        leave.setDataScope((short) 5);
        leave.setExpectedDepartmentIds(List.of(a));
        conflict(leave);
        assertThat(roles.getRoleById(id).getDepartmentIds()).containsExactlyInAnyOrder(a, b);
        leave.setExpectedDepartmentIds(List.of(b, a));
        assertThat(roles.updateRole(leave).getDepartmentIds()).isEmpty();
        conflict(add);
    }

    @Test
    void moveUpdatesOnlyLevelsAndRejectsCycles(FixtureSession db) {
        var root = role(db);
        var branch = role(db);
        var leaf = role(db);
        var child = patch(leaf);
        child.setParentId(branch);
        child.setRemark("keep");
        roles.updateRole(child);
        var move = patch(branch);
        move.setParentId(root);
        roles.updateRole(move);
        var result = roles.getRoleById(leaf);
        assertThat(result.getRoleLevel()).isEqualTo(3);
        assertThat(result.getRemark()).isEqualTo("keep");
        var cycle = patch(root);
        cycle.setParentId(leaf);
        assertThatThrownBy(() -> roles.updateRole(cycle))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.ROLE_HIERARCHY_CONTAINS_A_CYCLE));
        assertThat(roles.getRoleById(root).getParentId()).isNull();
    }

    @Test
    void onlyOneConcurrentReplacementFromSameSnapshotCommits(FixtureSession db) throws Exception {
        var role = role(db);
        var a = permission(db, role);
        var b = permission(db, role);
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = executor.submit(() -> replace(start, role, a));
            var right = executor.submit(() -> replace(start, role, b));
            var won = left.get(10, TimeUnit.SECONDS);
            assertThat(right.get(10, TimeUnit.SECONDS)).isNotEqualTo(won);
            assertThat(roles.getRoleById(role).getPermissions())
                    .extracting(p -> p.getId())
                    .containsExactly(won ? a : b);
        }
    }

    private boolean replace(CyclicBarrier start, String id, String permission) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            roles.updateRole(permissions(id, List.of(), List.of(permission)));
            return true;
        } catch (CommonException e) {
            assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_CHANGED);
            return false;
        }
    }

    private void conflict(RoleUpdateCommand change) {
        assertThatThrownBy(() -> roles.updateRole(change))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_CHANGED));
    }

    private String binding(String role, String permission) {
        return jdbc.queryForObject(
                "SELECT id FROM upms_role_permission WHERE role_id = ? AND permission_id = ?",
                String.class,
                role,
                permission);
    }

    private static RoleUpdateCommand patch(String id) {
        var change = new RoleUpdateCommand();
        change.setId(id);
        return change;
    }

    private static RoleUpdateCommand permissions(String id, List<String> expected, List<String> target) {
        var change = patch(id);
        change.setExpectedPermissionIds(expected);
        change.setPermissionIds(target);
        return change;
    }

    private static String role(FixtureSession db) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", id),
                                Map.of("role_name", id, "role_code", id, "created_at", now, "updated_at", now))),
                UUID.randomUUID().toString());
    }

    private static String department(FixtureSession db, String role) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_department", "id", id),
                                Map.of("dept_name", id, "dept_code", id, "created_at", now, "updated_at", now)),
                        FixturePlan.reserve(RowKey.of("upms_role_department", Map.of("role_id", role, "dept_id", id)))),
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
                                        id,
                                        "permission_code",
                                        id,
                                        "permission_type",
                                        1,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.reserve(
                                RowKey.of("upms_role_permission", Map.of("role_id", role, "permission_id", id)))),
                UUID.randomUUID().toString());
    }
}
