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
package io.github.loadup.modules.upms.infrastructure.repository;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.infrastructure.converter.PermissionConverter;
import io.github.loadup.modules.upms.infrastructure.dataobject.PermissionDO;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Permission gateway backed by JDBC. */
@Repository
public class PermissionGatewayImpl implements PermissionGateway {
    private final NamedParameterJdbcTemplate jdbc;
    private final JdbcClient queries;
    private final Clock clock;
    private final IdGenerator ids;
    private final PermissionConverter converter;

    public PermissionGatewayImpl(
            NamedParameterJdbcTemplate jdbc, PermissionConverter converter, Clock clock, IdGenerator ids) {
        this.jdbc = jdbc;
        this.queries = JdbcClient.create(jdbc);
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
    }

    @Override
    @Transactional
    public Permission save(Permission permission) {
        PermissionDO row = converter.toDataObject(permission);
        if (row.getId() == null) {
            row.setId(ids.generate());
        }
        lockAncestors(row.getId(), row.getParentId());
        var now = LocalDateTime.now(clock);
        if (row.getCreatedAt() == null) {
            row.setCreatedAt(now);
        }
        row.setUpdatedAt(now);
        int inserted = jdbc.update("""
            INSERT INTO upms_permission (id, parent_id, permission_name, permission_code,
                permission_type, resource_path, http_method, icon, component_path, sort_order, visible,
                status, remark, created_by, updated_by, created_at, updated_at)
            VALUES (:id, :parentId, :permissionName, :permissionCode, :permissionType,
                :resourcePath, :httpMethod, :icon, :componentPath, COALESCE(:sortOrder, 0),
                COALESCE(:visible, TRUE), COALESCE(:status, 1), :remark, :createdBy, :updatedBy,
                :createdAt, :updatedAt)
            """, new BeanPropertySqlParameterSource(row));
        if (inserted != 1) {
            throw new IncorrectResultSizeDataAccessException(1, inserted);
        }
        return converter.toEntity(row);
    }

    @Override
    @Transactional
    public Permission update(Permission permission) {
        PermissionDO row = converter.toDataObject(permission);
        lockAncestors(row.getId(), row.getParentId());
        row.setUpdatedAt(LocalDateTime.now(clock));
        int changed = jdbc.update("""
            UPDATE upms_permission SET parent_id = COALESCE(:parentId, parent_id),
                permission_name = COALESCE(:permissionName, permission_name),
                permission_code = COALESCE(:permissionCode, permission_code),
                permission_type = COALESCE(:permissionType, permission_type),
                resource_path = :resourcePath, http_method = :httpMethod,
                icon = :icon, component_path = :componentPath,
                sort_order = COALESCE(:sortOrder, sort_order), visible = COALESCE(:visible, visible),
                status = COALESCE(:status, status), remark = COALESCE(:remark, remark),
                updated_by = COALESCE(:updatedBy, updated_by), updated_at = :updatedAt
            WHERE id = :id
            """, new BeanPropertySqlParameterSource(row));
        if (changed != 1) {
            throw new IncorrectResultSizeDataAccessException(1, changed);
        }
        return lockForUpdate(row.getId(), null);
    }

    @Override
    public Permission lockForUpdate(String id, String parentId) {
        if (id == null || id.isBlank()) {
            throw new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND);
        }
        var endpoints = parentId == null || "0".equals(parentId) ? List.of(id) : List.of(id, parentId);
        return jdbc
                .query(
                        "SELECT * FROM upms_permission WHERE id IN (:ids) ORDER BY id FOR UPDATE",
                        params().addValue("ids", endpoints),
                        BeanPropertyRowMapper.newInstance(PermissionDO.class))
                .stream()
                .filter(row -> id.equals(row.getId()))
                .findFirst()
                .map(converter::toEntity)
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND));
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        var params = params().addValue("id", id);
        lockForUpdate(id, null);
        // A plain SELECT may still see an older MySQL REPEATABLE READ snapshot.
        if (!jdbc.queryForList(
                        "SELECT id FROM upms_permission WHERE parent_id = :id LIMIT 1 FOR UPDATE", params, String.class)
                .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.PERMISSION_CONTAINS_CHILD_PERMISSIONS);
        }
        jdbc.update("DELETE FROM upms_role_permission WHERE permission_id = :id", params);
        if (jdbc.update("DELETE FROM upms_permission WHERE id = :id", params) != 1) {
            throw new CommonException(UpmsResultCodeEnum.PERMISSION_NOT_FOUND);
        }
    }

    @Override
    public Optional<Permission> findById(String id) {
        return queries.sql("SELECT * FROM upms_permission WHERE id = :id")
                .param("id", id)
                .query(PermissionDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public Optional<Permission> findByPermissionCode(String permissionCode) {
        return queries.sql("SELECT * FROM upms_permission WHERE permission_code = :permission_code")
                .param("permission_code", permissionCode)
                .query(PermissionDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public List<Permission> findByIds(List<String> ids) {
        return ids.isEmpty() ? List.of() : find("p.id IN (:value)", ids);
    }

    @Override
    public List<Permission> findByRoleId(String roleId) {
        return find(
                "EXISTS (SELECT 1 FROM upms_role_permission rp WHERE rp.permission_id = p.id AND rp.role_id = :value)",
                roleId);
    }

    @Override
    public List<Permission> findSummariesByIds(List<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return queries.sql("""
                SELECT id, permission_name, permission_code, permission_type FROM upms_permission WHERE id IN (:ids)
                """).param("ids", ids).query(PermissionDO.class).list().stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Permission> findByParentId(String parentId) {
        return queries
                .sql("SELECT * FROM upms_permission WHERE parent_id = :parent_id")
                .param("parent_id", parentId)
                .query(PermissionDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Permission> findByPermissionType(Short permissionType) {
        return queries
                .sql("SELECT * FROM upms_permission WHERE permission_type = :permission_type")
                .param("permission_type", permissionType)
                .query(PermissionDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Permission> findAll() {
        return queries.sql("SELECT * FROM upms_permission WHERE TRUE").query(PermissionDO.class).list().stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Permission> findAllEnabled() {
        return queries
                .sql("SELECT * FROM upms_permission WHERE status = :status")
                .param("status", (short) 1)
                .query(PermissionDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Permission> findMenuPermissions() {
        return queries
                .sql("SELECT * FROM upms_permission WHERE permission_type IN (1, 2) AND status = 1 ORDER BY sort_order")
                .query(PermissionDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public boolean existsByPermissionCode(String permissionCode) {
        return queries.sql("SELECT COUNT(*) FROM upms_permission WHERE permission_code = :permission_code")
                        .param("permission_code", permissionCode)
                        .query(Long.class)
                        .single()
                > 0;
    }

    private void lockAncestors(String id, String parentId) {
        var visited = new HashSet<String>();
        visited.add(id);
        String next = parentId;
        while (next != null && !"0".equals(next)) {
            if (!visited.add(next)) {
                throw new CommonException(UpmsResultCodeEnum.PERMISSION_HIERARCHY_CONTAINS_A_CYCLE);
            }
            var parents = jdbc.queryForList(
                    "SELECT parent_id FROM upms_permission WHERE id = :id FOR SHARE",
                    params().addValue("id", next),
                    String.class);
            if (parents.isEmpty()) {
                throw new CommonException(UpmsResultCodeEnum.PARENT_PERMISSION_DOES_NOT_EXIST);
            }
            next = parents.getFirst();
        }
    }

    private List<Permission> find(String predicate, Object value) {
        return jdbc
                .query(
                        "SELECT p.id, p.parent_id, p.permission_name, p.permission_code, p.permission_type,"
                                + " p.resource_path, p.http_method, p.icon, p.component_path, p.sort_order, p.visible,"
                                + " p.status, p.remark, p.created_by, p.updated_by, p.created_at, p.updated_at"
                                + " FROM upms_permission p WHERE "
                                + predicate,
                        params().addValue("value", value),
                        BeanPropertyRowMapper.newInstance(PermissionDO.class))
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    private MapSqlParameterSource params() {
        return new MapSqlParameterSource();
    }
}
