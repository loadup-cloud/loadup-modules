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
import static io.github.loadup.modules.upms.service.DepartmentUserFixture.NEW_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.TestApplication;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.PasswordLoginStrategy;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.command.UserUpdateCommand;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.service.DepartmentUserFixture.Names;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.starter.TestifyTest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@TestifyTest(classes = TestApplication.class)
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class UserServiceIT {

    private final UserService userService;

    @Autowired
    UserServiceIT(UserService userService) {
        this.userService = userService;
    }

    @Test
    void createsUserInAnExistingDepartment(FixtureSession db) {
        var user = db.given(NEW_USER, new Names("Engineering", "Grace"));
        var department = user.department();
        UserCreateCommand command = user.command();

        UserDetailDTO created = userService.createUser(command);

        assertThat(created.getId()).isNotBlank();
        assertThat(created.getUsername()).isEqualTo(command.getUsername());
        assertThat(created.getDeptId()).isEqualTo(department.id());
        assertThat(created.getDeptName()).isEqualTo(department.name());
        db.expect(user.userKey(), "id", created.getId());
        db.expect(user.userKey(), "dept_id", department.id());
        db.expect(user.userKey(), "email", command.getEmail());
        db.expect(user.userKey(), "status", command.getStatus());
    }

    @Test
    void mobileResetRejectsChangedPhoneAndStalePassword(
            FixtureSession db, @Autowired UserGateway users, @Autowired JdbcTemplate jdbc) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        String id = member.id();
        String old = users.findById(id).orElseThrow().getPassword();
        jdbc.update(
                "UPDATE upms_user SET mobile = ?, mobile_verified = TRUE, status = 1, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                "13812345678",
                id);
        assertThat(users.resetPasswordWithVerifiedMobile(id, "13812345679", old, "next"))
                .isFalse();
        assertThat(users.resetPasswordWithVerifiedMobile(id, "13812345678", old, "next"))
                .isTrue();
        assertThat(users.resetPasswordWithVerifiedMobile(id, "13812345678", old, "stale"))
                .isFalse();
    }

    @Test
    void staleLoginAndPasswordChangeCannotUndoReset(FixtureSession db, @Autowired UserGateway users) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        var stale = users.findById(member.id()).orElseThrow();
        assertThat(users.changePassword(member.id(), stale.getPassword(), "new-hash"))
                .isTrue();
        assertThat(users.recordLoginSuccess(stale, "127.0.0.1", LocalDateTime.now()))
                .isFalse();
        assertThat(users.recordLoginFailure(member.id(), stale.getPassword(), 1))
                .isFalse();
        assertThat(users.changePassword(member.id(), stale.getPassword(), "stale-hash"))
                .isFalse();
        stale.setNickname("Grace");
        var current = users.updateProfile(stale);
        assertThat(current.getPassword()).isEqualTo("new-hash");
        assertThat(current.getNickname()).isEqualTo("Grace");
        assertThat(current.getLoginFailCount()).isZero();
        assertThat(current.getLastLoginTime()).isNull();
    }

    @Test
    void concurrentFailuresStopAtThresholdAndAdminUnlockRestoresLogin(FixtureSession db, @Autowired UserGateway users)
            throws Exception {
        String id = db.given(EXISTING_USER, new Names("Operations", "Ada")).id();
        var observed = users.findById(id).orElseThrow();
        var start = new CyclicBarrier(8);
        var writes = new ArrayList<Future<Boolean>>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 8; i++) {
                writes.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return users.recordLoginFailure(id, observed.getPassword(), 5);
                }));
            }
            int counted = 0;
            for (var write : writes) {
                if (write.get(10, TimeUnit.SECONDS)) {
                    counted++;
                }
            }
            assertThat(counted).isEqualTo(5);
        }
        var locked = users.findById(id).orElseThrow();
        assertThat(locked.getStatus()).isEqualTo((short) 2);
        assertThat(locked.getLoginFailCount()).isEqualTo(5);
        assertThat(locked.getLockedTime()).isNotNull();
        assertThat(locked.getAccountNonLocked()).isFalse();
        assertThat(users.recordLoginSuccess(observed, "127.0.0.1", LocalDateTime.now()))
                .isFalse();
        var enable = new UserUpdateCommand();
        enable.setId(id);
        enable.setStatus((short) 1);
        assertThatThrownBy(() -> userService.updateUser(enable))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.OPERATION_NOT_ALLOWED));
        assertThat(users.findById(id).orElseThrow().getAccountNonLocked()).isFalse();
        userService.unlockUser(id);
        var unlocked = users.findById(id).orElseThrow();
        assertThat(unlocked.isActive()).isTrue();
        assertThat(unlocked.getLoginFailCount()).isZero();
        assertThat(unlocked.getLockedTime()).isNull();
    }

    @Test
    void failedAuthenticationSurvivesCallerRollback(
            FixtureSession db,
            @Autowired UserGateway users,
            @Autowired PasswordLoginStrategy login,
            @Autowired PlatformTransactionManager manager) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        var credentials = new LoginCredentials();
        credentials.setUsername(member.username());
        credentials.setPassword("wrong");
        var transaction = new TransactionTemplate(manager);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> login.authenticate(credentials)))
                .isInstanceOf(CommonException.class);
        assertThat(users.findById(member.id()).orElseThrow().getLoginFailCount())
                .isOne();
    }

    @Test
    void manualLockOverridesTemporaryLockAndUnlockPreservesDisabledStatus(
            FixtureSession db, @Autowired UserGateway users, @Autowired JdbcTemplate jdbc) {
        String id = db.given(EXISTING_USER, new Names("Operations", "Ada")).id();
        var account = users.findById(id).orElseThrow();
        assertThat(users.recordLoginFailure(id, account.getPassword(), 1)).isTrue();
        var timedLock = users.findById(id).orElseThrow().getLockedTime();
        var temporary = userService.getUserById(id);
        assertThat(temporary.getStatus()).isEqualTo((short) 2);
        assertThat(temporary.getAccountNonLocked()).isFalse();
        assertThat(temporary.getLockedTime()).isEqualTo(timedLock);
        userService.lockUser(id);
        assertThat(userService.getUserById(id).getStatus()).isEqualTo((short) 1);
        assertThat(userService.getUserById(id).getAccountNonLocked()).isFalse();
        assertThat(users.releaseExpiredLock(id, timedLock)).isFalse();
        var manual = users.findById(id).orElseThrow();
        assertThat(manual.temporaryLockExpired(manual.getLockedTime().plusDays(1), 30))
                .isFalse();
        assertThat(manual.isActive()).isFalse();
        jdbc.update("UPDATE upms_user SET status = 0, updated_at = CURRENT_TIMESTAMP WHERE id = ?", id);
        userService.unlockUser(id);
        var disabled = users.findById(id).orElseThrow();
        assertThat(disabled.getStatus()).isZero();
        assertThat(disabled.isActive()).isFalse();
        assertThat(disabled.getLockedTime()).isNull();
    }

    @Test
    void expiredLockAllowsCorrectPasswordAndClearsFailureState(
            FixtureSession db,
            @Autowired UserGateway users,
            @Autowired PasswordLoginStrategy login,
            @Autowired JdbcTemplate jdbc) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        jdbc.update("""
                UPDATE upms_user SET status = 2, account_non_locked = FALSE, login_fail_count = 5,
                    locked_time = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?
                """, LocalDateTime.now().minusDays(1), member.id());
        var credentials = new LoginCredentials();
        credentials.setUsername(member.username());
        credentials.setPassword("read-only-test-fixture");
        assertThat(login.authenticate(credentials).getUserId()).isEqualTo(member.id());
        var active = users.findById(member.id()).orElseThrow();
        assertThat(active.isActive()).isTrue();
        assertThat(active.getLoginFailCount()).isZero();
        assertThat(active.getLockedTime()).isNull();
        assertThat(active.getLastLoginTime()).isNotNull();
    }

    @Test
    void omittedAndRepeatedContactsKeepVerification(FixtureSession db, @Autowired JdbcTemplate jdbc) {
        var update = verifiedProfile(db, jdbc, "13900001001");
        update.setNickname("Grace");
        var preserved = userService.updateUser(update);
        assertThat(preserved.getRealName()).isEqualTo("Ada");
        assertThat(preserved.getEmail()).isNotBlank();
        assertThat(preserved.getMobile()).isEqualTo("13900001001");
        assertThat(preserved.isEmailVerified()).isTrue();
        assertThat(preserved.isMobileVerified()).isTrue();

        update.setEmail(preserved.getEmail());
        update.setMobile(preserved.getMobile());
        var repeated = userService.updateUser(update);
        assertThat(repeated.isEmailVerified()).isTrue();
        assertThat(repeated.isMobileVerified()).isTrue();
    }

    @Test
    void clearingSensitiveFieldsPersistsNullAndReleasesUniqueValues(
            FixtureSession db, @Autowired JdbcTemplate jdbc, @Autowired UserGateway users) {
        var update = verifiedProfile(db, jdbc, "13900001003");
        var original = users.findById(update.getId()).orElseThrow();
        update.setRealName("");
        update.setEmail("");
        update.setMobile("");
        var cleared = userService.updateUser(update);
        assertThat(cleared.getRealName()).isNull();
        assertThat(cleared.getEmail()).isNull();
        assertThat(cleared.getMobile()).isNull();
        assertThat(cleared.isEmailVerified()).isFalse();
        assertThat(cleared.isMobileVerified()).isFalse();

        var stored = users.findById(update.getId()).orElseThrow();
        assertThat(stored.getRealName()).isNull();
        assertThat(stored.getEmail()).isNull();
        assertThat(stored.getMobile()).isNull();
        assertThat(stored.getEmailVerified()).isFalse();
        assertThat(stored.getMobileVerified()).isFalse();
        assertThat(users.existsByEmail(original.getEmail())).isFalse();
        assertThat(users.existsByMobile(original.getMobile())).isFalse();
    }

    @Test
    void replacingOneContactOnlyInvalidatesItsOwnVerification(
            FixtureSession db, @Autowired JdbcTemplate jdbc, @Autowired UserGateway users) {
        var update = verifiedProfile(db, jdbc, "13900001004");
        var stale = users.findById(update.getId()).orElseThrow();
        update.setEmail("new-" + stale.getEmail());
        var changed = userService.updateUser(update);
        assertThat(changed.getEmail()).isEqualTo(update.getEmail());
        assertThat(changed.isEmailVerified()).isFalse();
        assertThat(changed.isMobileVerified()).isTrue();

        // Even an old verified snapshot cannot transfer verification to another number.
        stale.setEmail(changed.getEmail());
        stale.setMobile("13900001002");
        var replaced = users.updateProfile(stale);
        assertThat(replaced.getMobile()).isEqualTo(stale.getMobile());
        assertThat(replaced.getEmailVerified()).isFalse();
        assertThat(replaced.getMobileVerified()).isFalse();
    }

    @Test
    void blankDepartmentIsRejectedWithoutChangingTheProfile(FixtureSession db) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        var update = new UserUpdateCommand();
        update.setId(member.id());
        update.setDeptId("");
        update.setNickname("Grace");
        assertThatThrownBy(() -> userService.updateUser(update))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.DEPARTMENT_DOES_NOT_EXIST_OR_IS_DISABLED));
        var stored = userService.getUserById(member.id());
        assertThat(stored.getDeptId()).isEqualTo(member.department().id());
        assertThat(stored.getNickname()).isEqualTo("Ada");
    }

    private UserUpdateCommand verifiedProfile(FixtureSession db, JdbcTemplate jdbc, String mobile) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        jdbc.update("""
                UPDATE upms_user SET real_name = 'Ada', email = ?, mobile = ?,
                    email_verified = TRUE, mobile_verified = TRUE, updated_at = CURRENT_TIMESTAMP WHERE id = ?
                """, member.username() + "@example.test", mobile, member.id());
        var update = new UserUpdateCommand();
        update.setId(member.id());
        return update;
    }

    @Test
    void readsUserWithItsDepartment(FixtureSession db) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));

        UserDetailDTO found = userService.getUserById(member.id());

        assertThat(found.getId()).isEqualTo(member.id());
        assertThat(found.getUsername()).isEqualTo(member.username());
        assertThat(found.getNickname()).isEqualTo("Ada");
        assertThat(found.getDeptId()).isEqualTo(member.department().id());
        assertThat(found.getDeptName()).isEqualTo(member.department().name());
    }
}
