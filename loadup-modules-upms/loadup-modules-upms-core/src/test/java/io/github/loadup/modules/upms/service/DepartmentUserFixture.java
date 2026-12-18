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

import static io.github.loadup.testify.fixture.FixturePlan.insert;
import static io.github.loadup.testify.fixture.FixturePlan.reserve;

import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.RowKey;
import io.github.loadup.testify.fixture.TestifyFixture;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

final class DepartmentUserFixture {

    static final TestifyFixture<Names, NewUser> NEW_USER = DepartmentUserFixture::planNewUser;
    static final TestifyFixture<Names, ExistingUser> EXISTING_USER = DepartmentUserFixture::planExistingUser;

    private DepartmentUserFixture() {}

    private static FixturePlan<NewUser> planNewUser(Names names) {
        Department department = new Department(UUID.randomUUID().toString(), names.departmentName());
        String username = newUsername();
        var command = new UserCreateCommand();
        command.setUsername(username);
        command.setPassword("Testify-Upms7!Oct");
        command.setNickname(names.nickname());
        command.setDeptId(department.id());
        command.setEmail(username + "@example.test");
        command.setStatus((short) 1);
        command.setCreatedBy("testify");

        // The service generates the primary key, so cleanup uses the test-owned username.
        RowKey user = RowKey.of("upms_user", "username", username);
        return FixturePlan.of(
                new NewUser(department, command, user),
                insertDepartment(department, LocalDateTime.now()),
                reserve(user));
    }

    private static FixturePlan<ExistingUser> planExistingUser(Names names) {
        Department department = new Department(UUID.randomUUID().toString(), names.departmentName());
        var member = new ExistingUser(UUID.randomUUID().toString(), newUsername(), department);
        LocalDateTime now = LocalDateTime.now();
        RowKey user = RowKey.of("upms_user", Map.of("id", member.id(), "dept_id", department.id()));
        return FixturePlan.of(
                member,
                insertDepartment(department, now),
                insert(
                        user,
                        Map.of(
                                "username",
                                member.username(),
                                "nickname",
                                names.nickname(),
                                "password",
                                "{noop}read-only-test-fixture",
                                "created_at",
                                now,
                                "updated_at",
                                now)));
    }

    private static FixturePlan.Operation insertDepartment(Department department, LocalDateTime now) {
        return insert(
                RowKey.of("upms_department", "id", department.id()),
                Map.of(
                        "dept_code",
                        "test_" + department.id(),
                        "dept_name",
                        department.name(),
                        "created_at",
                        now,
                        "updated_at",
                        now));
    }

    private static String newUsername() {
        return "test_" + UUID.randomUUID().toString().replace("-", "");
    }

    record Names(String departmentName, String nickname) {}

    record Department(String id, String name) {}

    record NewUser(Department department, UserCreateCommand command, RowKey userKey) {}

    record ExistingUser(String id, String username, Department department) {}
}
