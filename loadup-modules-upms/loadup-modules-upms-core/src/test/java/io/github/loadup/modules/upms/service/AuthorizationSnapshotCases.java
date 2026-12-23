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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.github.loadup.modules.upms.app.service.LoginAuthorizationService;
import io.github.loadup.modules.upms.client.command.AccessCheckCommand;
import io.github.loadup.modules.upms.client.facade.AccessCheckFacade;
import io.github.loadup.modules.upms.client.facade.PermissionFacade;
import io.github.loadup.modules.upms.client.facade.UserSensitiveReadFacade;
import io.github.loadup.modules.upms.client.query.SensitiveReadPurpose;
import io.github.loadup.modules.upms.client.query.UserSensitiveQuery;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class AuthorizationSnapshotCases {
    @Autowired
    AccessCheckFacade checks;

    @Autowired
    LoginAuthorizationService login;

    @Autowired
    PermissionFacade permissions;

    @Autowired
    UserSensitiveReadFacade sensitive;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    RoleGateway roles;

    @MockitoSpyBean
    UserGateway users;

    @Test
    void cannotCombineOldScopeWithNewPermission(FixtureSession db) {
        String user = member(db);
        String role = role(db, user);
        var first = new AtomicBoolean(true);
        doAnswer(call -> {
                    assertSnapshot();
                    var assigned = call.callRealMethod();
                    // Commit on a separate connection after reading ALL but before reading the grants.
                    if (first.getAndSet(false)) {
                        var writer = new TransactionTemplate(transactions);
                        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                        writer.executeWithoutResult(status -> {
                            assertThat(jdbc.update(
                                            "UPDATE upms_role SET data_scope = 5, updated_at = ? WHERE id = ?",
                                            LocalDateTime.now(),
                                            role))
                                    .isOne();
                            jdbc.update("""
                            INSERT INTO upms_role_permission (id, role_id, permission_id, created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?)
                            """, role, role, role, LocalDateTime.now(), LocalDateTime.now());
                        });
                    }
                    return assigned;
                })
                .when(roles)
                .findByUserId(user);
        var other = new AccessCheckCommand(user, role, "other", null);
        var caller = new TransactionTemplate(transactions);
        caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        caller.executeWithoutResult(
                status -> assertThat(checks.check(other).allowed()).isFalse());
        assertThat(first.get()).isFalse();
        assertThat(checks.check(other).allowed()).isFalse();
        assertThat(checks.check(new AccessCheckCommand(user, role, user, null)).allowed())
                .isTrue();
        var authorities = login.load(user).orElseThrow();
        assertThat(authorities.roleCodes()).containsExactly(role);
        assertThat(authorities.permissionCodes()).containsExactly(role);
        assertThat(permissions.getUserPermissions(user)).hasSize(1);
        assertThat(permissions.getUserMenuTree(user)).hasSize(1);
        verify(roles, times(6)).findByUserId(user);
    }

    @Test
    void inheritedGrantDoesNotAddParentAuthority(FixtureSession db) {
        var user = member(db);
        var child = role(db, user);
        var now = LocalDateTime.now();
        var parent = db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", id),
                                Map.of(
                                        "role_name",
                                        id,
                                        "role_code",
                                        id,
                                        "data_scope",
                                        5,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.insert(
                                RowKey.of("upms_role_permission", "id", id),
                                Map.of("role_id", id, "permission_id", child, "created_at", now, "updated_at", now))),
                UUID.randomUUID().toString());
        jdbc.update(
                "UPDATE upms_role SET parent_role_id = ?, role_level = 2, updated_at = ? WHERE id = ?",
                parent,
                now,
                child);
        var authorities = login.load(user).orElseThrow();
        assertThat(authorities.roleCodes()).containsExactly(child);
        assertThat(authorities.permissionCodes()).containsExactly(child);
        assertThat(checks.check(new AccessCheckCommand(user, child, "other", null))
                        .allowed())
                .isFalse();
        assertThat(checks.check(new AccessCheckCommand(user, child, user, null)).grantingRoleCode())
                .isEqualTo(parent);
    }

    @Test
    void sensitiveSubjectAndDecisionShareTheSnapshot(FixtureSession db) {
        var user = member(db);
        var actor = member(db);
        var connection = new AtomicReference<Object>();
        doAnswer(call -> {
                    assertSnapshot();
                    connection.set(TransactionSynchronizationManager.getResource(jdbc.getDataSource()));
                    return call.callRealMethod();
                })
                .when(users)
                .findById(user);
        doAnswer(call -> {
                    assertSnapshot();
                    assertThat(connection.get())
                            .isNotNull()
                            .isSameAs(TransactionSynchronizationManager.getResource(jdbc.getDataSource()));
                    return call.callRealMethod();
                })
                .when(users)
                .findById(actor);
        assertThatThrownBy(() ->
                        sensitive.read(actor, new UserSensitiveQuery(user, SensitiveReadPurpose.CUSTOMER_SUPPORT)))
                .isInstanceOf(AccessDeniedException.class);
        verify(users).findById(actor);
    }

    private static void assertSnapshot() {
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly())
                .isTrue();
        assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    private static String member(FixtureSession db) {
        return db.given(DepartmentUserFixture.EXISTING_USER, new DepartmentUserFixture.Names("Operations", "Ada"))
                .id();
    }

    private static String role(FixtureSession db, String user) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", id),
                                Map.of(
                                        "role_name",
                                        id,
                                        "role_code",
                                        id,
                                        "data_scope",
                                        1,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.insert(
                                RowKey.of("upms_user_role", "id", id),
                                Map.of("user_id", user, "role_id", id, "created_at", now, "updated_at", now)),
                        FixturePlan.insert(
                                RowKey.of("upms_permission", "id", id),
                                Map.of(
                                        "permission_name",
                                        id,
                                        "permission_code",
                                        id,
                                        "permission_type",
                                        1,
                                        "visible",
                                        true,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.reserve(RowKey.of("upms_role_permission", "id", id))),
                UUID.randomUUID().toString());
    }
}
