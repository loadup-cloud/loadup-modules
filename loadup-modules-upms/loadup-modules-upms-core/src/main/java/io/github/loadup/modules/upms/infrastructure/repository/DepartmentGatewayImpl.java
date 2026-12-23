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
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.infrastructure.converter.DepartmentConverter;
import io.github.loadup.modules.upms.infrastructure.dataobject.DepartmentDO;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Department gateway backed by JDBC. */
@Repository
public class DepartmentGatewayImpl implements DepartmentGateway {
    private static final int MOVE_BATCH_SIZE = 500;
    private final NamedParameterJdbcTemplate jdbc;
    private final JdbcClient queries;
    private final Clock clock;
    private final IdGenerator ids;
    private final DepartmentConverter converter;

    public DepartmentGatewayImpl(
            NamedParameterJdbcTemplate jdbc, DepartmentConverter converter, Clock clock, IdGenerator ids) {
        this.jdbc = jdbc;
        this.queries = JdbcClient.create(jdbc);
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
    }

    @Override
    @Transactional
    public Department save(Department department) {
        DepartmentDO row = converter.toDataObject(department);
        lockLeader(row.getLeaderUserId());
        if (row.getParentId() == null) {
            row.setParentId("0");
        }
        row.setDeptLevel(childLevel(row.getParentId()));
        if (row.getId() == null) {
            row.setId(ids.generate());
        }
        var now = LocalDateTime.now(clock);
        if (row.getCreatedAt() == null) {
            row.setCreatedAt(now);
        }
        row.setUpdatedAt(now);
        int inserted = jdbc.update("""
            INSERT INTO upms_department (id, parent_id, dept_name, dept_code, dept_level,
                sort_order, leader_user_id, phone, email, status, remark, created_by, updated_by,
                created_at, updated_at)
            VALUES (:id, :parentId, :deptName, :deptCode, COALESCE(:deptLevel, 1),
                COALESCE(:sortOrder, 0), :leaderUserId, :mobile, :email, COALESCE(:status, 1),
                :remark, :createdBy, :updatedBy, :createdAt, :updatedAt)
            """, new BeanPropertySqlParameterSource(row));
        requireCount(1, inserted);
        return findById(row.getId()).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND));
    }

    @Override
    @Transactional
    public Department update(Department department) {
        DepartmentDO row = converter.toDataObject(department);
        lockLeader(row.getLeaderUserId());
        row.setUpdatedAt(LocalDateTime.now(clock));
        int changed = jdbc.update("""
            UPDATE upms_department SET dept_name = COALESCE(:deptName, dept_name),
                sort_order = COALESCE(:sortOrder, sort_order), leader_user_id = COALESCE(:leaderUserId, leader_user_id),
                phone = CASE WHEN :mobile = '' THEN NULL ELSE COALESCE(:mobile, phone) END,
                email = CASE WHEN :email = '' THEN NULL ELSE COALESCE(:email, email) END,
                status = COALESCE(:status, status),
                remark = COALESCE(:remark, remark), updated_by = COALESCE(:updatedBy, updated_by), updated_at = :updatedAt
            WHERE id = :id
            """, new BeanPropertySqlParameterSource(row));
        if (changed == 0) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND);
        }
        requireCount(1, changed);
        return findById(row.getId()).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND));
    }

    @Override
    @Transactional
    public void move(String id, String parentId) {
        if (id.equals(parentId)) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CANNOT_BE_ITS_OWN_PARENT);
        }
        // Acquire opposing moves' endpoint locks in a consistent order.
        boolean root = "0".equals(parentId);
        var endpoints = root ? List.of(id) : List.of(id, parentId);
        var levels = new HashMap<String, Integer>();
        jdbc.query("""
                SELECT id, dept_level, status FROM upms_department WHERE id IN (:ids) ORDER BY id FOR UPDATE
                """, params().addValue("ids", endpoints), rs -> {
            levels.put(rs.getString("id"), rs.getShort("status") == 1 ? rs.getInt("dept_level") : null);
        });
        if (!levels.containsKey(id)) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND);
        }
        if (!root && levels.get(parentId) == null) {
            throw new CommonException(UpmsResultCodeEnum.NEW_PARENT_DEPARTMENT_NOT_FOUND);
        }
        int rootLevel = root ? 1 : Math.incrementExact(levels.get(parentId));
        int level = rootLevel;
        var now = LocalDateTime.now(clock);
        var visited = new HashSet<String>();
        visited.add(id);
        List<String> parents = List.of(id);
        // Read each level only after locking its parents. A concurrent insert either participates
        // in this move or reads the new level when its parent lock becomes available.
        while (!parents.isEmpty()) {
            level = Math.incrementExact(level);
            var next = new ArrayList<String>();
            for (int start = 0; start < parents.size(); start += MOVE_BATCH_SIZE) {
                var batch = parents.subList(start, Math.min(start + MOVE_BATCH_SIZE, parents.size()));
                var children = jdbc.queryForList("""
                        SELECT id FROM upms_department WHERE parent_id IN (:parents) ORDER BY id FOR UPDATE
                        """, params().addValue("parents", batch), String.class);
                for (String child : children) {
                    if (child.equals(parentId) || !visited.add(child)) {
                        throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CYCLE);
                    }
                }
                next.addAll(children);
            }
            for (int start = 0; start < next.size(); start += MOVE_BATCH_SIZE) {
                var batch = next.subList(start, Math.min(start + MOVE_BATCH_SIZE, next.size()));
                requireCount(
                        batch.size(),
                        jdbc.update(
                                """
                        UPDATE upms_department SET dept_level = :level, updated_at = :now WHERE id IN (:ids)
                        """,
                                params().addValue("level", level)
                                        .addValue("now", now)
                                        .addValue("ids", batch)));
            }
            parents = next;
        }
        requireCount(
                1,
                jdbc.update(
                        """
                UPDATE upms_department SET parent_id = :parent, dept_level = :level, updated_at = :now WHERE id = :id
                """,
                        params().addValue("parent", parentId)
                                .addValue("level", rootLevel)
                                .addValue("now", now)
                                .addValue("id", id)));
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        var values = params().addValue("id", id);
        if (jdbc.queryForList("SELECT id FROM upms_department WHERE id = :id FOR UPDATE", values, String.class)
                .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND);
        }
        if (hasChildren(id)) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CONTAINS_CHILD_DEPARTMENTS);
        }
        if (hasUsers(id)) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CONTAINS_USERS);
        }
        jdbc.update("DELETE FROM upms_role_department WHERE dept_id = :id", values);
        requireCount(1, jdbc.update("DELETE FROM upms_department WHERE id = :id", values));
    }

    @Override
    public Map<String, String> findNamesByIds(List<String> ids) {
        var names = new HashMap<String, String>();
        if (!ids.isEmpty()) {
            jdbc.query(
                    "SELECT id, dept_name FROM upms_department WHERE id IN (:ids)",
                    params().addValue("ids", ids),
                    rs -> {
                        names.put(rs.getString("id"), rs.getString("dept_name"));
                    });
        }
        return names;
    }

    @Override
    public Optional<Department> findById(String id) {
        return queries.sql("SELECT d.*, d.phone AS mobile FROM upms_department d WHERE id = :id")
                .param("id", id)
                .query(DepartmentDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public Optional<Department> findByDeptCode(String deptCode) {
        return queries.sql("SELECT d.*, d.phone AS mobile FROM upms_department d WHERE dept_code = :dept_code")
                .param("dept_code", deptCode)
                .query(DepartmentDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public List<Department> findByParentId(String parentId) {
        return queries
                .sql("SELECT d.*, d.phone AS mobile FROM upms_department d WHERE parent_id = :parent_id")
                .param("parent_id", parentId)
                .query(DepartmentDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Department> findAll() {
        return queries
                .sql("SELECT d.*, d.phone AS mobile FROM upms_department d WHERE TRUE")
                .query(DepartmentDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Department> findAllEnabled() {
        return queries
                .sql("SELECT d.*, d.phone AS mobile FROM upms_department d WHERE status = :status")
                .param("status", (short) 1)
                .query(DepartmentDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public List<Department> findRootDepartments() {
        return findAll().stream()
                .filter(dept -> dept.getParentId() == null || "0".equals(dept.getParentId()))
                .toList();
    }

    @Override
    public boolean existsByDeptCode(String deptCode) {
        return queries.sql("SELECT COUNT(*) FROM upms_department WHERE dept_code = :dept_code")
                        .param("dept_code", deptCode)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public boolean hasChildren(String deptId) {
        return queries.sql("SELECT COUNT(*) FROM upms_department WHERE parent_id = :parent_id")
                        .param("parent_id", deptId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public boolean hasUsers(String deptId) {
        return queries.sql("SELECT COUNT(*) FROM upms_user WHERE dept_id = :dept_id")
                        .param("dept_id", deptId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    private int childLevel(String parentId) {
        if ("0".equals(parentId)) {
            return 1;
        }
        var levels = jdbc.queryForList("""
                SELECT dept_level FROM upms_department WHERE id = :id AND status = 1 FOR UPDATE
                """, params().addValue("id", parentId), Integer.class);
        if (levels.isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.PARENT_DEPARTMENT_NOT_FOUND);
        }
        return Math.incrementExact(levels.getFirst());
    }

    private void lockLeader(String id) {
        if (id != null
                && jdbc.queryForList(
                                "SELECT id FROM upms_user WHERE id = :id FOR UPDATE",
                                params().addValue("id", id),
                                String.class)
                        .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_LEADER_NOT_FOUND);
        }
    }

    private static void requireCount(int expected, int actual) {
        if (actual != expected) {
            throw new IncorrectResultSizeDataAccessException(expected, actual);
        }
    }

    private MapSqlParameterSource params() {
        return new MapSqlParameterSource();
    }
}
