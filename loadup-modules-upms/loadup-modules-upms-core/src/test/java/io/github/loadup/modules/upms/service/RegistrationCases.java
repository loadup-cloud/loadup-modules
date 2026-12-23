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

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.AuthenticationFacade;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
                        FixturePlan.reserve(RowKey.of("upms_user_role", "role_id", "signup_role"))),
                new UserRegisterCommand(" signup_user ", " Valid12345! ", " ", " signup@example.org ", " "));
    }
}
