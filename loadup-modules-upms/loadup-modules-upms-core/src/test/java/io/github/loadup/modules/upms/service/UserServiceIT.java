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

import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.TestApplication;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.service.DepartmentUserFixture.Names;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.starter.TestifyTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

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
