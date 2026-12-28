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
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;

import io.github.loadup.commons.request.query.IdQuery;
import io.github.loadup.modules.upms.client.command.UserUpdateCommand;
import io.github.loadup.modules.upms.client.dto.LoginEntryDTO;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.client.facade.AccountSecurityFacade;
import io.github.loadup.modules.upms.client.facade.UserFacade;
import io.github.loadup.modules.upms.client.query.UserPageQuery;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Stubber;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class UserQueryCases {
    @Autowired
    UserFacade users;

    @Autowired
    AccountSecurityFacade security;

    @MockitoSpyBean
    JdbcClient client;

    @MockitoSpyBean
    RoleGateway roles;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Test
    void manualLockIsVisibleInListAndDetailWithoutChangingEnablement(FixtureSession db) {
        var dept = seed(db);
        for (var name : List.of("alpha", "beta")) {
            var query = UserPageQuery.builder().deptId(dept).username(name).build();
            var before = users.queryUsers(query).getData().iterator().next();
            assertThat(before.getAccountNonLocked()).isTrue();
            assertThat(before.getCanAssignRoles()).isEqualTo(name.equals("beta"));
            assertThat(before.getCanAssignRolesWhenEnabled()).isTrue();
            users.lockUser(before.getId());
            var detail = users.getUserById(before.getId());
            assertThat(detail.getStatus()).isEqualTo(before.getStatus());
            assertThat(detail.getAccountNonLocked()).isFalse();
            assertThat(detail.getCanAssignRoles()).isFalse();
            assertThat(detail.getCanAssignRolesWhenEnabled()).isFalse();
            assertThat(detail.getLockedTime()).isNotNull();
            assertThat(users.queryUsers(query).getData()).singleElement().satisfies(row -> {
                assertThat(row.getStatus()).isEqualTo(before.getStatus());
                assertThat(row.getAccountNonLocked()).isFalse();
                assertThat(row.getLockedTime()).isEqualTo(detail.getLockedTime());
            });
            users.unlockUser(before.getId());
            var unlocked = users.getUserById(before.getId());
            assertThat(unlocked.getStatus()).isEqualTo(before.getStatus());
            assertThat(unlocked.getAccountNonLocked()).isTrue();
            assertThat(unlocked.getLockedTime()).isNull();
        }
    }

    @Test
    void expiredAccountsAndCredentialsPreventNewRolesEvenAfterEnabling(FixtureSession db) {
        var dept = seed(db);
        for (var name : List.of("alpha", "beta")) {
            var query = UserPageQuery.builder().deptId(dept).username(name).build();
            var id = users.queryUsers(query).getData().iterator().next().getId();
            for (boolean accountValid : List.of(true, false)) {
                jdbc.update(
                        "UPDATE upms_user SET account_non_expired = ?, credentials_non_expired = ? WHERE id = ?",
                        accountValid,
                        !accountValid,
                        id);
                var detail = users.getUserById(id);
                assertThat(detail.getAccountNonLocked()).isTrue();
                assertThat(detail.getCanAssignRoles()).isFalse();
                assertThat(detail.getCanAssignRolesWhenEnabled()).isFalse();
                assertThat(users.queryUsers(query).getData()).singleElement().satisfies(row -> {
                    assertThat(row.getCanAssignRoles()).isFalse();
                    assertThat(row.getCanAssignRolesWhenEnabled()).isFalse();
                });
            }
        }
    }

    @Test
    void combinesLiteralNameFiltersAndExactContacts(FixtureSession db) {
        var dept = seed(db);
        var query = UserPageQuery.builder().keyword("  %_  ").deptId(dept);
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("beta", "alpha");
        query.username("alp");
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("alpha");
        query.username(null);
        query.nickname("Twin");
        query.realName("Ada");
        query.status((short) 0);
        query.email(" alpha@example.org ");
        query.mobile("13800000001");
        assertThat(users.queryUsers(query.build()).getPageInfo().totalCount()).isOne();
        query.realName("Bea");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.realName(null);
        query.nickname("Ada");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.nickname(null);
        query.email("alpha@");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.email(null);
        query.mobile("1380000000");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.mobile(null);
        query.status((short) 1);
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("beta");
        query.status(null);
        query.keyword("example.org");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.keyword("Ada");
        query.deptId("missing");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
        query.deptId(dept);
        assertThat(users.queryUsers(query.build()).getData()).hasSize(1);
        query.keyword(null);
        query.username("Ada");
        assertThat(users.queryUsers(query.build()).getData()).isEmpty();
    }

    @Test
    void breaksTiesByIdAndPreservesCountBeyondLastPage(FixtureSession db) {
        var query = UserPageQuery.builder()
                .deptId(seed(db))
                .size(1)
                .sortBy("nickname")
                .sortOrder("asc");
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("alpha");
        query.page(2);
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("beta");
        query.sortBy("createdAt");
        query.sortOrder("DESC");
        assertThat(users.queryUsers(query.build()).getData())
                .extracting(UserDetailDTO::getUsername)
                .containsExactly("beta");
        query.page(4);
        var page = users.queryUsers(query.build());
        assertThat(page.getData()).isEmpty();
        assertThat(page.getPageInfo().totalCount()).isEqualTo(3L);
    }

    @Test
    void detailReadsUserRolesAndDepartmentFromOneSnapshot(FixtureSession db) {
        var dept = seed(db);
        var user = dept + "a";
        changeAssociationsDuringRead(dept, user).doCallRealMethod().when(roles).findByUserId(user);

        var before = users.getUserById(new IdQuery(user));
        assertThat(before.getDeptName()).isEqualTo("Original");
        assertThat(before.getRoles())
                .singleElement()
                .satisfies(role -> assertThat(role.getId()).isEqualTo(dept));

        var after = users.getUserById(new IdQuery(user));
        assertThat(after.getDeptName()).isEqualTo("Renamed");
        assertThat(after.getRoles()).isEmpty();
    }

    @Test
    void detailUsesCommittedStateWhileUpdateReturnsItsOwnWrites(FixtureSession db) {
        var dept = seed(db);
        var user = dept + "a";
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var update = new UserUpdateCommand();
            update.setId(user);
            update.setNickname("Changed");
            update.setExpectedRoleIds(List.of(dept));
            update.setRoleIds(List.of());
            var changed = users.updateUser(update);
            assertThat(changed.getNickname()).isEqualTo("Changed");
            assertThat(changed.getRoles()).isEmpty();

            var committed = users.getUserById(user);
            assertThat(committed.getNickname()).isEqualTo("Twin%_");
            assertThat(committed.getRoles()).hasSize(1);
        });
        assertThat(users.getUserById(user).getNickname()).isEqualTo("Changed");
    }

    private Stubber changeAssociationsDuringRead(String dept, String user) {
        return doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly())
                    .isTrue();
            assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                    .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            var writer = new TransactionTemplate(transactions);
            writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            writer.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM upms_user_role WHERE user_id = ?", user);
                jdbc.update(
                        "UPDATE upms_department SET dept_name = ?, updated_at = ? WHERE id = ?",
                        "Renamed",
                        LocalDateTime.now(),
                        dept);
            });
            return call.callRealMethod();
        });
    }

    @Test
    void relatedRowsUseTheSameSnapshotAsThePage(FixtureSession db) {
        var dept = seed(db);
        var query = UserPageQuery.builder().deptId(dept).username("alpha").build();
        var user = dept + "a";
        changeAssociationsDuringRead(dept, user).doCallRealMethod().when(roles).findRoleIdsByUserIds(List.of(user));
        assertThat(users.queryUsers(query).getData()).singleElement().satisfies(row -> {
            assertThat(row.getDeptName()).isEqualTo("Original");
            assertThat(row.getRoles()).singleElement().satisfies(role -> {
                assertThat(role.getRoleCode()).isEqualTo(dept);
                assertThat(role.getStatus()).isEqualTo((short) 0);
            });
        });
        assertThat(users.queryUsers(query).getData()).singleElement().satisfies(row -> {
            assertThat(row.getDeptName()).isEqualTo("Renamed");
            assertThat(row.getRoles()).isEmpty();
        });
    }

    @Test
    void loginHistoryBreaksTimeTiesAndKeepsTheTotalOnEmptyPages(FixtureSession db) {
        var user = seedLogins(db);
        assertThat(security.loginHistory(user, 1, 2).getData())
                .extracting(LoginEntryDTO::id)
                .containsExactly(user + "0", user + "2");
        assertThat(security.loginHistory(user, 2, 2).getData())
                .extracting(LoginEntryDTO::id)
                .containsExactly(user + "1");
        var empty = security.loginHistory(user, 3, 2);
        assertThat(empty.getData()).isEmpty();
        assertThat(empty.getPageInfo().totalCount()).isEqualTo(3L);
    }

    @Test
    void loginHistoryUsesTheSameSnapshotWhenCleanupCommitsAfterCount(FixtureSession db) {
        var user = seedLogins(db);
        var cleaned = new AtomicBoolean();
        doAnswer(call -> {
                    if (cleaned.compareAndSet(false, true)) {
                        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly())
                                .isTrue();
                        assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                                .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
                        var writer = new TransactionTemplate(transactions);
                        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                        writer.executeWithoutResult(
                                status -> assertThat(jdbc.update("DELETE FROM upms_login_log WHERE id = ?", user + "1"))
                                        .isEqualTo(1));
                    }
                    return call.callRealMethod();
                })
                .when(client)
                .sql(contains("ORDER BY login_time"));
        var page = security.loginHistory(user, 1, 10);
        assertThat(cleaned).isTrue();
        assertThat(page.getPageInfo().totalCount()).isEqualTo(3L);
        assertThat(page.getData()).hasSize(3);
        assertThat(security.loginHistory(user, 1, 10).getPageInfo().totalCount())
                .isEqualTo(2L);
    }

    private static String seedLogins(FixtureSession db) {
        var at = LocalDateTime.of(2026, 10, 21, 9, 30);
        return db.given(
                id -> FixturePlan.of(
                        id,
                        login(id + "1", id, at),
                        login(id + "2", id, at),
                        login(id + "0", id, at.plusSeconds(1)),
                        login(id + "4", id + "other", at.plusSeconds(2))),
                UUID.randomUUID().toString());
    }

    private static FixturePlan.Operation login(String id, String user, LocalDateTime at) {
        return FixturePlan.insert(
                RowKey.of("upms_login_log", "id", id),
                Map.of("user_id", user, "username", user, "login_time", at, "created_at", at, "updated_at", at));
    }

    private static String seed(FixtureSession db) {
        var now = LocalDateTime.now();
        return db.given(
                id -> FixturePlan.of(
                        id,
                        FixturePlan.insert(
                                RowKey.of("upms_department", "id", id),
                                Map.of("dept_name", "Original", "dept_code", id, "created_at", now, "updated_at", now)),
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", id),
                                Map.of(
                                        "role_name",
                                        "Old",
                                        "role_code",
                                        id,
                                        "status",
                                        0,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        member(id, "alpha", "Ada", "Twin%_", "13800000001", 0, now),
                        member(id, "beta", "Bea", "Twin%_", "13800000002", 1, now),
                        member(id, "charlie", "Chris", "TwinXX", "13800000003", 2, now),
                        FixturePlan.insert(
                                RowKey.of("upms_user_role", "id", id),
                                Map.of("user_id", id + "a", "role_id", id, "created_at", now, "updated_at", now))),
                UUID.randomUUID().toString());
    }

    private static FixturePlan.Operation member(
            String dept, String name, String realName, String nickname, String mobile, int status, LocalDateTime now) {
        return FixturePlan.insert(
                RowKey.of("upms_user", "id", dept + name.charAt(0)),
                Map.of(
                        "username",
                        name,
                        "dept_id",
                        dept,
                        "real_name",
                        realName,
                        "nickname",
                        nickname,
                        "email",
                        name + "@example.org",
                        "mobile",
                        mobile,
                        "status",
                        status,
                        "password",
                        "{noop}fixture-only",
                        "created_at",
                        now,
                        "updated_at",
                        now));
    }
}
