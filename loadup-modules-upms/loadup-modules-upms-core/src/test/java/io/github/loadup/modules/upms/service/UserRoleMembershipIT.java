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

import static io.github.loadup.modules.upms.service.DepartmentUserFixture.EXISTING_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.TestApplication;
import io.github.loadup.modules.upms.app.service.RoleService;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.client.command.UserUpdateCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.service.DepartmentUserFixture.Names;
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
class UserRoleMembershipIT {
    @Autowired
    UserService users;

    @Autowired
    RoleService roles;

    @Autowired
    RoleGateway memberships;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void replacementPreservesUnchangedRowsAndRejectsStaleEditors(FixtureSession db) {
        var user = member(db);
        var a = role(db, user);
        var b = role(db, user);
        roles.assignRoleToUser(a, user);
        String original = relation(user, a);
        var patch = patch(user, List.of(a), List.of(b, a, a));
        users.updateUser(patch);
        assertThat(relation(user, a)).isEqualTo(original);
        roles.removeRoleFromUser(a, user);
        patch.setNickname("stale");
        assertThatThrownBy(() -> users.updateUser(patch))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.USER_ROLES_CHANGED));
        assertThat(users.getUserById(user).getNickname()).isEqualTo("Ada");
        assertThat(memberships.getUserRoleIds(user)).containsExactly(b);
        users.updateUser(patch(user, List.of(b), List.of()));
        assertThat(memberships.getUserRoleIds(user)).isEmpty();
    }

    @Test
    void inactiveAccountsCanRevokeButCannotGainRoles(FixtureSession db) {
        var user = member(db);
        var a = role(db, user);
        var b = role(db, user);
        roles.assignRoleToUser(a, user);
        var patch = new UserUpdateCommand();
        patch.setId(user);
        patch.setStatus((short) 0);
        users.updateUser(patch);
        assertThatThrownBy(() -> roles.assignRoleToUser(b, user))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.ACCOUNT_IS_NOT_ACTIVE));
        assertThatThrownBy(() -> users.updateUser(patch(user, List.of(a), List.of(b))))
                .isInstanceOf(CommonException.class);
        assertThat(memberships.getUserRoleIds(user)).containsExactly(a);
        roles.removeRoleFromUser(a, user);
        roles.removeRoleFromUser(a, user);
        assertThat(memberships.getUserRoleIds(user)).isEmpty();
    }

    @Test
    void disabledRolesMayBeRetainedButNotReassigned(FixtureSession db) {
        var user = member(db);
        var a = role(db, user);
        var b = role(db, user);
        roles.assignRoleToUser(a, user);
        jdbc.update("UPDATE upms_role SET status = 0, updated_at = CURRENT_TIMESTAMP WHERE id = ?", a);
        users.updateUser(patch(user, List.of(a), List.of(a, b)));
        roles.removeRoleFromUser(a, user);
        assertThatThrownBy(() -> users.updateUser(patch(user, List.of(b), List.of(a))))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_IS_DISABLED));
        assertThat(memberships.getUserRoleIds(user)).containsExactly(b);
    }

    @Test
    void concurrentGrantAndReplacementNeverLoseAnIndependentGrant(FixtureSession db) throws Exception {
        var user = member(db);
        var a = role(db, user);
        var b = role(db, user);
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var grant = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                roles.assignRoleToUser(a, user);
                return null;
            });
            var replacement = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    users.updateUser(patch(user, List.of(), List.of(b)));
                    return true;
                } catch (CommonException rejected) {
                    assertThat(rejected.getResultCode()).isEqualTo(UpmsResultCodeEnum.USER_ROLES_CHANGED);
                    return false;
                }
            });
            grant.get(10, TimeUnit.SECONDS);
            var expected = replacement.get(10, TimeUnit.SECONDS) ? List.of(a, b) : List.of(a);
            assertThat(memberships.getUserRoleIds(user)).containsExactlyInAnyOrderElementsOf(expected);
            String original = relation(user, a);
            roles.assignRoleToUser(a, user);
            assertThat(relation(user, a)).isEqualTo(original);
        }
    }

    private String relation(String user, String role) {
        return jdbc.queryForObject(
                "SELECT id FROM upms_user_role WHERE user_id = ? AND role_id = ?", String.class, user, role);
    }

    private static UserUpdateCommand patch(String user, List<String> expected, List<String> target) {
        var patch = new UserUpdateCommand();
        patch.setId(user);
        patch.setExpectedRoleIds(expected);
        patch.setRoleIds(target);
        return patch;
    }

    private static String member(FixtureSession db) {
        return db.given(EXISTING_USER, new Names("Operations", "Ada")).id();
    }

    private static String role(FixtureSession db, String user) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", id),
                                Map.of("role_name", id, "role_code", id, "created_at", now, "updated_at", now)),
                        FixturePlan.reserve(RowKey.of("upms_user_role", Map.of("user_id", user, "role_id", id)))),
                UUID.randomUUID().toString());
    }
}
