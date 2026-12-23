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
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.service.OAuthRegistrationService;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.OAuthLoginStrategy;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthProvider;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthUserInfo;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.AuthenticationFacade;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

abstract class RegistrationCases {
    @Autowired
    AuthenticationFacade authentication;

    @Autowired
    UserGateway users;

    @Autowired
    PasswordEncoder encoder;

    @Test
    void assignsConfiguredMembershipAndNormalizesOnlyProfileFields(FixtureSession db) {
        var command = prepare(db, 1, 1);
        var result = authentication.register(command);
        assertThat(result.getUsername()).isEqualTo("signup_user");
        assertThat(result.getNickname()).isEqualTo("signup_user");
        assertThat(result.getDeptId()).isEqualTo("signup_dept");
        assertThat(result.getRoles())
                .singleElement()
                .satisfies(role -> assertThat(role.getRoleCode()).isEqualTo("SIGNUP_USER"));
        var saved = users.findById(result.getId()).orElseThrow();
        assertThat(saved.getEmail()).isEqualTo("signup@example.org");
        assertThat(saved.getMobile()).isNull();
        assertThat(saved.getEmailVerified()).isFalse();
        assertThat(saved.getMobileVerified()).isFalse();
        assertThat(encoder.matches(command.password(), saved.getPassword())).isTrue();
        reject(command, UpmsResultCodeEnum.USERNAME_ALREADY_EXISTS);
    }

    @Test
    void disabledDepartmentRejectsRegistration(FixtureSession db) {
        reject(prepare(db, 0, 1), UpmsResultCodeEnum.DEPARTMENT_DOES_NOT_EXIST_OR_IS_DISABLED);
        assertThat(users.findByUsername("signup_user")).isEmpty();
    }

    @Test
    void disabledRoleRollsBackInsertedUser(FixtureSession db) {
        reject(prepare(db, 1, 0), UpmsResultCodeEnum.ROLE_IS_DISABLED);
        assertThat(users.findByUsername("signup_user")).isEmpty();
    }

    @Autowired
    OAuthRegistrationService oauth;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserOAuthBindingGateway bindings;

    @Autowired
    RoleGateway roles;

    @Test
    void oauthRegistrationPersistsOnlyExplicitVerificationAndUsesConfiguredMembership(FixtureSession db) {
        prepare(db, 1, 1);
        var profile = OAuthUserInfo.builder()
                .openId("subject")
                .email(" oauth@example.org ")
                .mobile("13967045829")
                .mobileVerified(true)
                .nickname("x".repeat(51))
                .avatar(" ")
                .build();
        var created = oauth.register(profile, "test", new OAuthToken("token", null, null, null));
        var user = users.findById(created.getId()).orElseThrow();
        assertThat(user.getDeptId()).isEqualTo("signup_dept");
        assertThat(user.getNickname()).isNull();
        assertThat(user.getAvatar()).isNull();
        assertThat(user.getEmail()).isEqualTo("oauth@example.org");
        assertThat(user.getEmailVerified()).isFalse();
        assertThat(user.getMobileVerified()).isTrue();
        assertThat(roles.findByUserId(user.getId()))
                .singleElement()
                .satisfies(role -> assertThat(role.getRoleCode()).isEqualTo("SIGNUP_USER"));
        assertThat(bindings.findByProviderAndOpenId("test", "subject")
                        .orElseThrow()
                        .getUserId())
                .isEqualTo(user.getId());
    }

    @Autowired
    UpmsDTOConverter converter;

    @Autowired
    Clock clock;

    @Test
    void concurrentFirstLoginsReturnOneAccountAndOneMembership(FixtureSession db) throws Exception {
        prepare(db, 1, 1);
        var provider = mock(OAuthProvider.class);
        when(provider.getProviderName()).thenReturn("test");
        when(provider.exchangeToken("code", null)).thenReturn(new OAuthToken("token", null, null, null));
        when(provider.getUserInfo("token"))
                .thenAnswer(call -> OAuthUserInfo.builder().openId("subject").build());
        // Synchronize the two initial reads only. All writes and the conflict re-read hit the real database.
        var bothMissing = new CyclicBarrier(2);
        var reads = mock(UserOAuthBindingGateway.class);
        when(reads.findByProviderAndOpenId("test", "subject")).thenAnswer(call -> {
            var binding = bindings.findByProviderAndOpenId("test", "subject");
            if (binding.isEmpty()) {
                bothMissing.await(10, TimeUnit.SECONDS);
            }
            return binding;
        });
        var strategy = new OAuthLoginStrategy(List.of(provider), reads, users, oauth, converter, clock);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> strategy.authenticate(
                    LoginCredentials.builder().provider("test").code("code").build()));
            var second = executor.submit(() -> strategy.authenticate(
                    LoginCredentials.builder().provider("test").code("code").build()));
            var one = first.get(30, TimeUnit.SECONDS);
            var two = second.get(30, TimeUnit.SECONDS);
            assertThat(one.getUserId()).isEqualTo(two.getUserId());
            assertThat(one.isNewUser()).isNotEqualTo(two.isNewUser());
            assertThat(bindings.findByProviderAndOpenId("test", "subject")
                            .orElseThrow()
                            .getUserId())
                    .isEqualTo(one.getUserId());
        }
        assertThat(users.findByUsername("test_subject_1")).isEmpty();
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM upms_user_role WHERE role_id = ?", Long.class, "signup_role"))
                .isEqualTo(1L);
    }

    @Test
    void losingOAuthBindingInsertRollsBackTheNewUserAndMembership(FixtureSession db) {
        prepare(db, 1, 1);
        var profile = OAuthUserInfo.builder().openId("subject").build();
        var token = new OAuthToken("token", null, null, null);
        var winner = oauth.register(profile, "test", token);
        // Reproduce a second transaction that already observed a missing binding.
        assertThatExceptionOfType(DuplicateKeyException.class).isThrownBy(() -> oauth.register(profile, "test", token));
        assertThat(users.findByUsername("test_subject_1")).isEmpty();
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM upms_user_role WHERE role_id = ?", Long.class, "signup_role"))
                .isEqualTo(1L);
        assertThat(bindings.findByProviderAndOpenId("test", "subject")
                        .orElseThrow()
                        .getUserId())
                .isEqualTo(winner.getId());
    }

    @Test
    void invalidOAuthContactCannotBeMarkedVerifiedOrPersisted(FixtureSession db) {
        prepare(db, 1, 1);
        var profile = OAuthUserInfo.builder()
                .openId("subject")
                .email("invalid")
                .emailVerified(true)
                .build();
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> oauth.register(profile, "test", new OAuthToken("token", null, null, null)))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.OPERATION_FAILED));
        assertThat(users.findByUsername("test_subject")).isEmpty();
        assertThat(bindings.findByProviderAndOpenId("test", "subject")).isEmpty();
    }

    @Test
    void disabledOAuthRoleRollsBackRegistration(FixtureSession db) {
        prepare(db, 1, 0);
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> oauth.register(
                        OAuthUserInfo.builder().openId("subject").build(),
                        "test",
                        new OAuthToken("token", null, null, null)))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_IS_DISABLED));
        assertThat(users.findByUsername("test_subject")).isEmpty();
        assertThat(bindings.findByProviderAndOpenId("test", "subject")).isEmpty();
    }

    private void reject(UserRegisterCommand command, UpmsResultCodeEnum expected) {
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> authentication.register(command))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(expected));
    }

    private static UserRegisterCommand prepare(FixtureSession db, int departmentStatus, int roleStatus) {
        var now = LocalDateTime.now();
        return db.given(
                command -> FixturePlan.of(
                        command,
                        FixturePlan.insert(
                                RowKey.of("upms_department", "id", "signup_dept"),
                                Map.of(
                                        "dept_name",
                                        "Signup",
                                        "dept_code",
                                        "SIGNUP",
                                        "status",
                                        departmentStatus,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.insert(
                                RowKey.of("upms_role", "id", "signup_role"),
                                Map.of(
                                        "role_name",
                                        "Signup",
                                        "role_code",
                                        "SIGNUP_USER",
                                        "status",
                                        roleStatus,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now)),
                        FixturePlan.reserve(RowKey.of("upms_user", "username", command.username())),
                        FixturePlan.reserve(RowKey.of("upms_user", "username", "test_subject")),
                        FixturePlan.reserve(RowKey.of("upms_user", "username", "test_subject_1")),
                        FixturePlan.reserve(RowKey.of("upms_user_oauth_binding", "open_id", "subject")),
                        FixturePlan.reserve(RowKey.of("upms_user_role", "role_id", "signup_role"))),
                new UserRegisterCommand(" signup_user ", " Valid12345! ", " ", " signup@example.org ", " "));
    }
}
