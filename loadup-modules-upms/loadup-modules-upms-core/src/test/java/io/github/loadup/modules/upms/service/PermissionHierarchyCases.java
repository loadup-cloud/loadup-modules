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
import io.github.loadup.modules.upms.app.service.PermissionService;
import io.github.loadup.modules.upms.client.command.PermissionUpdateCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.testify.fixture.FixturePlan;
import io.github.loadup.testify.fixture.FixtureSession;
import io.github.loadup.testify.fixture.RowKey;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

abstract class PermissionHierarchyCases {
    @Autowired
    PermissionService permissions;

    @Autowired
    PlatformTransactionManager manager;

    @Autowired
    JdbcTemplate jdbc;

    abstract int isolation();

    @Test
    void deleteSeesChildCommittedAfterInitialSnapshot(FixtureSession db) {
        var parent = node(db);
        var child = node(db);
        var reader = new TransactionTemplate(manager);
        reader.setIsolationLevel(isolation());
        var writer = new TransactionTemplate(manager);
        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThatThrownBy(() -> reader.executeWithoutResult(status -> {
                    assertThat(jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM upms_permission WHERE parent_id = ?", Long.class, parent))
                            .isZero();
                    writer.executeWithoutResult(transaction -> move(child, parent));
                    permissions.deletePermission(parent);
                }))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.PERMISSION_CONTAINS_CHILD_PERMISSIONS));
        assertThat(permissions.getPermissionById(parent).getId()).isEqualTo(parent);
        assertThat(permissions.getPermissionById(child).getParentId()).isEqualTo(parent);
        move(child, "0");
        permissions.deletePermission(parent);
        assertThatThrownBy(() -> permissions.deletePermission(parent))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode()).isEqualTo(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));
        assertThatThrownBy(() -> move(child, parent))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.PARENT_PERMISSION_DOES_NOT_EXIST));
    }

    @Test
    void movingPreservesOtherEditsAndExplicitBlanksClearOptionalFields(FixtureSession db) {
        var parent = node(db);
        var child = node(db);
        var change = new PermissionUpdateCommand();
        change.setId(child);
        change.setStatus((short) 0);
        change.setResourcePath("/reports");
        permissions.updatePermission(change);
        move(child, parent);
        var moved = permissions.getPermissionById(child);
        assertThat(moved.getStatus()).isZero();
        assertThat(moved.getResourcePath()).isEqualTo("/reports");
        var clear = new PermissionUpdateCommand();
        clear.setId(child);
        clear.setResourcePath("");
        var result = permissions.updatePermission(clear);
        assertThat(result.getResourcePath()).isNull();
        assertThat(result.getParentId()).isEqualTo(parent);
    }

    @Test
    void rejectsCycleAgainstLatestCommittedParentChain(FixtureSession db) {
        var first = node(db);
        var second = node(db);
        var third = node(db);
        move(second, first);
        move(third, second);
        assertThatThrownBy(() -> move(first, third))
                .isInstanceOfSatisfying(
                        CommonException.class,
                        e -> assertThat(e.getResultCode())
                                .isEqualTo(UpmsResultCodeEnum.PERMISSION_HIERARCHY_CONTAINS_A_CYCLE));
        assertThat(permissions.getPermissionById(first).getParentId()).isEqualTo("0");
    }

    private void move(String id, String parentId) {
        var patch = new PermissionUpdateCommand();
        patch.setId(id);
        patch.setParentId(parentId);
        permissions.updatePermission(patch);
    }

    private static String node(FixtureSession db) {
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
                                        "parent_id",
                                        "0",
                                        "permission_type",
                                        1,
                                        "created_at",
                                        now,
                                        "updated_at",
                                        now))),
                UUID.randomUUID().toString());
    }
}
