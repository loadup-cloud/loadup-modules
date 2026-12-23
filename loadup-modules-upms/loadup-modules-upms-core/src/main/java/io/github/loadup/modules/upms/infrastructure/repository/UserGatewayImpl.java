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

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.infrastructure.converter.UserConverter;
import io.github.loadup.modules.upms.infrastructure.dataobject.UserDO;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** User gateway backed by JDBC. */
@Repository
public class UserGatewayImpl implements UserGateway {
    private static final String FROM = " FROM upms_user WHERE ";
    private static final String COLUMNS =
            "id, username, nickname, real_name, dept_id, email, email_verified, mobile, mobile_verified,"
                    + " avatar, gender, birthday, status, account_non_expired, account_non_locked,"
                    + " credentials_non_expired, last_login_time, last_login_ip, login_fail_count, locked_time,"
                    + " password_update_time, remark, created_by, updated_by, created_at, updated_at";
    private static final String ACTIVE_CREDENTIAL = """
            WHERE id = :id AND password = :expectedHash AND status = 1
              AND account_non_locked = TRUE AND account_non_expired = TRUE AND credentials_non_expired = TRUE
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final JdbcClient queries;
    private final Clock clock;
    private final IdGenerator ids;
    private final UserConverter converter;

    public UserGatewayImpl(NamedParameterJdbcTemplate jdbc, UserConverter converter, Clock clock, IdGenerator ids) {
        this.jdbc = jdbc;
        this.queries = JdbcClient.create(jdbc);
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
    }

    @Override
    @Transactional
    public User save(User user) {
        UserDO row = converter.toDataObject(user);
        lockDepartment(row.getDeptId());
        if (row.getId() == null) {
            row.setId(ids.generate());
        }
        var now = LocalDateTime.now(clock);
        if (row.getCreatedAt() == null) {
            row.setCreatedAt(now);
        }
        row.setUpdatedAt(now);
        jdbc.update("""
            INSERT INTO upms_user (id, username, password, nickname, real_name, dept_id, email,
                email_verified, mobile, mobile_verified, avatar, gender, birthday, status, account_non_expired,
                account_non_locked, credentials_non_expired, last_login_time, last_login_ip, login_fail_count,
                locked_time, password_update_time, remark, created_by, updated_by, created_at, updated_at)
            VALUES (:id, :username, :password, :nickname, :realName, :deptId, :email,
                COALESCE(:emailVerified, FALSE), :mobile, COALESCE(:mobileVerified, FALSE), :avatar,
                COALESCE(:gender, 0), :birthday, COALESCE(:status, 1), COALESCE(:accountNonExpired, TRUE),
                COALESCE(:accountNonLocked, TRUE), COALESCE(:credentialsNonExpired, TRUE), :lastLoginTime,
                :lastLoginIp, COALESCE(:loginFailCount, 0), :lockedTime, :passwordUpdateTime, :remark,
                :createdBy, :updatedBy, :createdAt, :updatedAt)
            """, new BeanPropertySqlParameterSource(row));
        return converter.toEntity(row);
    }

    @Override
    @Transactional
    public User updateProfile(User changes) {
        UserDO row = converter.toDataObject(changes);
        if (row.getDeptId() != null) {
            // Match leader assignment and user deletion: lock the user before the department.
            lockUser(row.getId());
            lockDepartment(row.getDeptId());
        }
        row.setUpdatedAt(LocalDateTime.now(clock));
        // Compare against the stored contacts before assigning them (MySQL evaluates left to right).
        int changed = jdbc.update("""
            UPDATE upms_user SET nickname = COALESCE(:nickname, nickname),
                real_name = CASE WHEN :realName = '' THEN NULL ELSE COALESCE(:realName, real_name) END,
                dept_id = COALESCE(:deptId, dept_id),
                email_verified = CASE WHEN :email = '' OR :email <> COALESCE(email, '') THEN FALSE ELSE email_verified END,
                email = CASE WHEN :email = '' THEN NULL ELSE COALESCE(:email, email) END,
                mobile_verified = CASE WHEN :mobile = '' OR :mobile <> COALESCE(mobile, '') THEN FALSE ELSE mobile_verified END,
                mobile = CASE WHEN :mobile = '' THEN NULL ELSE COALESCE(:mobile, mobile) END,
                avatar = COALESCE(:avatar, avatar),
                gender = COALESCE(:gender, gender), birthday = COALESCE(:birthday, birthday),
                status = COALESCE(:status, status), remark = COALESCE(:remark, remark),
                updated_by = COALESCE(:updatedBy, updated_by), updated_at = :updatedAt
            WHERE id = :id AND (status <> 2 OR COALESCE(:status, 2) <> 1)
            """, new BeanPropertySqlParameterSource(row));
        if (changed != 1) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_NOT_ALLOWED);
        }
        return findById(row.getId()).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND));
    }

    @Override
    public boolean changePassword(String id, String expectedHash, String newHash) {
        return jdbc.update(
                        """
            UPDATE upms_user SET password = :newHash, password_update_time = :now, updated_at = :now
            """ + ACTIVE_CREDENTIAL,
                        params().addValue("id", id)
                                .addValue("expectedHash", expectedHash)
                                .addValue("newHash", newHash)
                                .addValue("now", LocalDateTime.now(clock)))
                == 1;
    }

    @Override
    public boolean recordLoginSuccess(User observed, String ip, LocalDateTime now) {
        return jdbc.update(
                        """
            UPDATE upms_user SET last_login_time = :now, last_login_ip = COALESCE(:ip, last_login_ip),
                login_fail_count = 0, locked_time = NULL, updated_at = :now
            """ + ACTIVE_CREDENTIAL + """
              AND COALESCE(email, '') = COALESCE(:email, '') AND COALESCE(mobile, '') = COALESCE(:mobile, '')
            """,
                        params().addValue("id", observed.getId())
                                .addValue("expectedHash", observed.getPassword())
                                .addValue("email", observed.getEmail())
                                .addValue("mobile", observed.getMobile())
                                .addValue("ip", ip)
                                .addValue("now", now))
                == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordLoginFailure(String id, String expectedHash, int threshold) {
        // MySQL evaluates assignments left to right. Test the old count before incrementing it.
        return jdbc.update(
                        """
            UPDATE upms_user SET
                status = CASE WHEN login_fail_count + 1 >= :threshold THEN 2 ELSE status END,
                account_non_locked = CASE WHEN login_fail_count + 1 >= :threshold THEN FALSE ELSE TRUE END,
                locked_time = CASE WHEN login_fail_count + 1 >= :threshold THEN :now ELSE NULL END,
                login_fail_count = login_fail_count + 1, updated_at = :now
            """ + ACTIVE_CREDENTIAL,
                        params().addValue("id", id)
                                .addValue("expectedHash", expectedHash)
                                .addValue("threshold", threshold)
                                .addValue("now", LocalDateTime.now(clock)))
                == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseExpiredLock(String id, LocalDateTime observedLockTime) {
        return jdbc.update(
                        """
            UPDATE upms_user SET status = 1, account_non_locked = TRUE,
                login_fail_count = 0, locked_time = NULL, updated_at = :now
            WHERE id = :id AND status = 2 AND account_non_locked = FALSE AND locked_time = :observed
            """,
                        params().addValue("id", id)
                                .addValue("observed", observedLockTime)
                                .addValue("now", LocalDateTime.now(clock)))
                == 1;
    }

    @Override
    public boolean lockAccount(String id, LocalDateTime now) {
        // A manual lock supersedes a temporary lock and must never expire automatically.
        return jdbc.update("""
            UPDATE upms_user SET status = CASE WHEN status = 2 THEN 1 ELSE status END,
                account_non_locked = FALSE, locked_time = :now, updated_at = :now WHERE id = :id
            """, params().addValue("id", id).addValue("now", now)) == 1;
    }

    @Override
    public boolean unlockAccount(String id) {
        return jdbc.update("""
            UPDATE upms_user SET status = CASE WHEN status = 2 THEN 1 ELSE status END,
                account_non_locked = TRUE, login_fail_count = 0, locked_time = NULL, updated_at = :now
            WHERE id = :id
            """, params().addValue("id", id).addValue("now", LocalDateTime.now(clock))) == 1;
    }

    @Override
    public boolean resetPasswordWithVerifiedEmail(String id, String email, String expectedHash, String newHash) {
        var parameters = params().addValue("id", id)
                .addValue("email", email)
                .addValue("expectedHash", expectedHash)
                .addValue("newHash", newHash)
                .addValue("now", LocalDateTime.now(clock));
        return jdbc.update("""
            UPDATE upms_user
            SET password = :newHash, password_update_time = :now, updated_at = :now
            WHERE id = :id AND email = :email AND email_verified = TRUE AND password = :expectedHash
              AND status = 1
            """, parameters) == 1;
    }

    @Override
    public boolean resetPasswordWithVerifiedMobile(String id, String mobile, String expectedHash, String newHash) {
        var parameters = params().addValue("id", id)
                .addValue("mobile", mobile)
                .addValue("expectedHash", expectedHash)
                .addValue("newHash", newHash)
                .addValue("now", LocalDateTime.now(clock));
        return jdbc.update("""
            UPDATE upms_user
            SET password = :newHash, password_update_time = :now, updated_at = :now
            WHERE id = :id AND mobile = :mobile AND mobile_verified = TRUE AND password = :expectedHash
              AND status = 1
            """, parameters) == 1;
    }

    @Override
    @Transactional
    public void deleteById(String id) {
        var params = params().addValue("id", id);
        lockUser(id);
        // Leader assignment holds the same user lock until the department write commits.
        jdbc.update("""
                UPDATE upms_department SET leader_user_id = NULL, updated_at = :now WHERE leader_user_id = :id
                """, params.addValue("now", LocalDateTime.now(clock)));
        jdbc.update("DELETE FROM upms_user_role WHERE user_id = :id", params);
        jdbc.update("DELETE FROM upms_user_oauth_binding WHERE user_id = :id", params);
        if (jdbc.update("DELETE FROM upms_user WHERE id = :id", params) != 1) {
            throw new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND);
        }
    }

    @Override
    public Optional<User> findById(String id) {
        return queries.sql("SELECT * FROM upms_user WHERE id = :id")
                .param("id", id)
                .query(UserDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return queries.sql("SELECT * FROM upms_user WHERE username = :username")
                .param("username", username)
                .query(UserDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return queries.sql("SELECT * FROM upms_user WHERE email = :email")
                .param("email", email)
                .query(UserDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public Optional<User> findByMobile(String mobile) {
        return queries.sql("SELECT * FROM upms_user WHERE mobile = :mobile")
                .param("mobile", mobile)
                .query(UserDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public List<User> findByDeptId(String deptId) {
        return queries
                .sql("SELECT * FROM upms_user WHERE dept_id = :dept_id")
                .param("dept_id", deptId)
                .query(UserDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public PageResult<User> search(PageQuery page, Filter filter) {
        var conditions = new ArrayList<String>();
        var args = params();
        if (filter.keyword() != null) {
            conditions.add("""
                    (POSITION(:keyword IN username) > 0 OR POSITION(:keyword IN nickname) > 0
                    OR POSITION(:keyword IN real_name) > 0)
                    """);
            args.addValue("keyword", filter.keyword());
        }
        if (filter.username() != null) {
            conditions.add("POSITION(:username IN username) > 0");
            args.addValue("username", filter.username());
        }
        if (filter.nickname() != null) {
            conditions.add("POSITION(:nickname IN nickname) > 0");
            args.addValue("nickname", filter.nickname());
        }
        if (filter.realName() != null) {
            conditions.add("POSITION(:realName IN real_name) > 0");
            args.addValue("realName", filter.realName());
        }
        if (filter.email() != null) {
            conditions.add("email = :email");
            args.addValue("email", filter.email());
        }
        if (filter.mobile() != null) {
            conditions.add("mobile = :mobile");
            args.addValue("mobile", filter.mobile());
        }
        if (filter.deptId() != null) {
            conditions.add("dept_id = :deptId");
            args.addValue("deptId", filter.deptId());
        }
        if (filter.status() != null) {
            conditions.add("status = :status");
            args.addValue("status", filter.status());
        }
        String predicate = conditions.isEmpty() ? "TRUE" : String.join(" AND ", conditions);
        long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM + predicate, args, Long.class);
        long offset = (page.page() - 1L) * page.size();
        if (offset >= total) {
            return PageResult.of(List.of(), total, page.page(), page.size());
        }
        String column = switch (filter.sort()) {
            case CREATED_AT -> "created_at";
            case USERNAME -> "username";
            case NICKNAME -> "(nickname IS NULL) ASC, nickname";
            case ID -> "id";
        };
        String direction = filter.descending() ? " DESC" : " ASC";
        String order = " ORDER BY " + column + direction
                + (filter.sort() == SortField.ID ? "" : ", id" + direction)
                + " LIMIT :limit OFFSET :offset";
        args.addValue("limit", page.size()).addValue("offset", offset);
        return PageResult.of(list(predicate, args, order), total, page.page(), page.size());
    }

    @Override
    public boolean existsByUsername(String username) {
        return queries.sql("SELECT COUNT(*) FROM upms_user WHERE username = :username")
                        .param("username", username)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public boolean existsByEmail(String email) {
        return queries.sql("SELECT COUNT(*) FROM upms_user WHERE email = :email")
                        .param("email", email)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public boolean existsByMobile(String mobile) {
        return queries.sql("SELECT COUNT(*) FROM upms_user WHERE mobile = :mobile")
                        .param("mobile", mobile)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public long countByDeptId(String deptId) {
        return queries.sql("SELECT COUNT(*) FROM upms_user WHERE dept_id = :dept_id")
                .param("dept_id", deptId)
                .query(Long.class)
                .single();
    }

    private void lockUser(String id) {
        if (jdbc.queryForList(
                        "SELECT id FROM upms_user WHERE id = :id FOR UPDATE", params().addValue("id", id), String.class)
                .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND);
        }
    }

    private void lockDepartment(String id) {
        if (id == null
                || jdbc.queryForList(
                                "SELECT id FROM upms_department WHERE id = :id AND status = 1 FOR SHARE",
                                params().addValue("id", id),
                                String.class)
                        .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_DOES_NOT_EXIST_OR_IS_DISABLED);
        }
    }

    private List<User> list(String predicate, MapSqlParameterSource params, String suffix) {
        return jdbc
                .query(
                        "SELECT " + COLUMNS + FROM + predicate + suffix,
                        params,
                        BeanPropertyRowMapper.newInstance(UserDO.class))
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    private MapSqlParameterSource params() {
        return new MapSqlParameterSource();
    }
}
