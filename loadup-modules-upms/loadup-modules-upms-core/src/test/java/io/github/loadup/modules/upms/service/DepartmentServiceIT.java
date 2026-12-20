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
import io.github.loadup.modules.upms.app.service.DepartmentService;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.client.command.DepartmentCreateCommand;
import io.github.loadup.modules.upms.client.command.DepartmentUpdateCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.service.DepartmentUserFixture.Names;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import io.github.loadup.testify.starter.TestifyTest;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@TestifyTest(classes = TestApplication.class)
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class DepartmentServiceIT {
    private final DepartmentService departments;

    @Autowired
    DepartmentServiceIT(DepartmentService departments) {
        this.departments = departments;
    }

    @Test
    void rejectsDescendantMoveAndPromotesTheWholeSubtree(FixtureSession db) {
        var root = create(db, null);
        var branch = create(db, root);
        var child = create(db, branch);
        var leaf = create(db, child);
        assertThatThrownBy(() -> departments.moveDepartment(root, leaf))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.DEPARTMENT_CYCLE));
        assertThat(departments.getDepartmentById(root).getParentId()).isEqualTo("0");
        assertThat(departments.getDepartmentById(child).getDeptLevel()).isEqualTo(3);
        departments.moveDepartment(branch, "0");
        var promoted = departments.getDepartmentTreeById(branch);
        assertThat(promoted.getParentId()).isEqualTo("0");
        assertThat(promoted.getDeptLevel()).isOne();
        assertThat(promoted.getChildren().getFirst().getDeptLevel()).isEqualTo(2);
        assertThat(departments.getDepartmentById(leaf).getDeptLevel()).isEqualTo(3);
        departments.moveDepartment(branch, root);
        assertThat(departments.getDepartmentById(leaf).getDeptLevel()).isEqualTo(4);
    }

    @Test
    void concurrentOpposingMovesCannotCommitACycle(FixtureSession db) throws Exception {
        var first = create(db, null);
        var second = create(db, null);
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> move(start, first, second));
            var b = executor.submit(() -> move(start, second, first));
            assertThat(a.get(10, TimeUnit.SECONDS)).isNotEqualTo(b.get(10, TimeUnit.SECONDS));
        }
        var a = departments.getDepartmentById(first);
        var b = departments.getDepartmentById(second);
        assertThat(a.getDeptLevel() + b.getDeptLevel()).isEqualTo(3);
        assertThat(a.getParentId().equals(second)).isNotEqualTo(b.getParentId().equals(first));
    }

    private boolean move(CyclicBarrier start, String id, String parent) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            departments.moveDepartment(id, parent);
            return true;
        } catch (CommonException rejected) {
            assertThat(rejected.getResultCode()).isEqualTo(UpmsResultCodeEnum.DEPARTMENT_CYCLE);
            return false;
        }
    }

    @Test
    void readsRejectExistingCyclesInsteadOfRecursingOrOmittingNodes(FixtureSession db, @Autowired JdbcTemplate jdbc) {
        var root = create(db, null);
        var child = create(db, root);
        jdbc.update(
                "UPDATE upms_department SET parent_id = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", child, root);
        assertThatThrownBy(() -> departments.getDepartmentTreeById(child))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.DEPARTMENT_CYCLE));
        assertThatThrownBy(departments::getDepartmentTree)
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.DEPARTMENT_CYCLE));
    }

    @Test
    void omittedContactsSurviveWhileEmptyContactsAreCleared(FixtureSession db) {
        var parent = create(db, null);
        var id = create(db, parent);
        var patch = new DepartmentUpdateCommand();
        patch.setId(id);
        patch.setMobile("13900000123");
        patch.setEmail("team@example.test");
        departments.updateDepartment(patch);
        var clear = new DepartmentUpdateCommand();
        clear.setId(id);
        clear.setEmail("");
        var saved = departments.updateDepartment(clear);
        assertThat(saved.getMobile()).isEqualTo("13900000123");
        assertThat(saved.getEmail()).isNull();
        assertThat(saved.getParentId()).isEqualTo(parent);
        assertThat(saved.getDeptLevel()).isEqualTo(2);
        assertThat(departments.getDepartmentById(id).getEmail()).isNull();
        clear.setMobile("");
        clear.setEmail(null);
        departments.updateDepartment(clear);
        assertThat(departments.getDepartmentById(id).getMobile()).isNull();
    }

    @Test
    void deletingALeaderDetachesEveryDepartmentAndRejectsStaleAssignments(
            FixtureSession db, @Autowired UserService users) {
        var member = db.given(EXISTING_USER, new Names("Operations", "Ada"));
        var primary = member.department().id();
        var other = create(db, null);
        var update = new DepartmentUpdateCommand();
        update.setLeaderUserId(member.id());
        update.setId(primary);
        departments.updateDepartment(update);
        update.setId(other);
        assertThat(departments.updateDepartment(update).getLeaderUserId()).isEqualTo(member.id());
        users.deleteUser(member.id());
        assertThat(departments.getDepartmentById(primary).getLeaderUserId()).isNull();
        assertThat(departments.getDepartmentById(other).getLeaderUserId()).isNull();
        assertThatThrownBy(() -> departments.updateDepartment(update))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        error -> assertThat(error.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.DEPARTMENT_LEADER_NOT_FOUND));
    }

    @Test
    void simultaneousDeleteAndAssignmentCannotLeaveADanglingLeader(FixtureSession db, @Autowired UserService users)
            throws Exception {
        var member = db.given(EXISTING_USER, new Names("Engineering", "Lin"));
        var target = create(db, null);
        var update = new DepartmentUpdateCommand();
        update.setId(target);
        update.setLeaderUserId(member.id());
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var assignment = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    departments.updateDepartment(update);
                } catch (CommonException rejected) {
                    assertThat(rejected.getResultCode()).isEqualTo(UpmsResultCodeEnum.DEPARTMENT_LEADER_NOT_FOUND);
                }
                return null;
            });
            var deletion = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                users.deleteUser(member.id());
                return null;
            });
            assignment.get(10, TimeUnit.SECONDS);
            deletion.get(10, TimeUnit.SECONDS);
        }
        assertThat(departments.getDepartmentById(target).getLeaderUserId()).isNull();
    }

    private String create(FixtureSession db, String parent) {
        var code = db.given(
                value -> FixturePlan.of(value, FixturePlan.reserve(RowKey.of("upms_department", "dept_code", value))),
                "test_" + UUID.randomUUID());
        var command = new DepartmentCreateCommand();
        command.setDeptCode(code);
        command.setDeptName(code);
        command.setParentId(parent);
        return departments.createDepartment(command).getId();
    }
}
