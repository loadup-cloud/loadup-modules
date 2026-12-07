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

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.database.jdbc.JdbcInsert;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.modules.upms.domain.model.UserOAuthBinding;
import io.github.loadup.modules.upms.infrastructure.converter.UserOAuthBindingConverter;
import io.github.loadup.modules.upms.infrastructure.dataobject.UserOAuthBindingDO;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** OAuth binding gateway backed by JDBC. */
@Component
public class UserOAuthBindingGatewayImpl implements UserOAuthBindingGateway {
    private final NamedParameterJdbcTemplate jdbc;
    private final JdbcClient queries;
    private final Clock clock;
    private final IdGenerator ids;
    private final UserOAuthBindingConverter converter;

    public UserOAuthBindingGatewayImpl(
            NamedParameterJdbcTemplate jdbc, UserOAuthBindingConverter converter, Clock clock, IdGenerator ids) {
        this.jdbc = jdbc;
        this.queries = JdbcClient.create(jdbc);
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
    }

    @Override
    @Transactional
    public UserOAuthBinding save(UserOAuthBinding binding) {
        var row = converter.toDO(binding);
        var users = jdbc.queryForList(
                "SELECT id FROM upms_user WHERE id = :userId AND deleted = FALSE AND status = 1 FOR UPDATE",
                params().addValue("userId", row.getUserId()),
                String.class);
        if (users.isEmpty()) {
            throw new IllegalArgumentException("Active user for OAuth binding not found");
        }
        if (row.getId() == null) {
            row.setId(ids.generate());
        }
        var now = LocalDateTime.now(clock);
        if (row.getCreatedAt() == null) {
            row.setCreatedAt(now);
        }
        row.setUpdatedAt(now);
        var values = new BeanPropertySqlParameterSource(row);
        int affected = JdbcInsert.ifAbsent(jdbc, "PRIMARY", """
            INSERT INTO upms_user_oauth_binding (id, user_id, provider, open_id, union_id,
                nickname, avatar, access_token, refresh_token, expires_at, bound_at, created_at, updated_at, deleted)
            VALUES (:id, :userId, :provider, :openId, :unionId, :nickname, :avatar,
                :accessToken, :refreshToken, :expiresAt, :boundAt, :createdAt, :updatedAt, FALSE)
            """, values);
        if (affected == 0) {
            affected = jdbc.update("""
                UPDATE upms_user_oauth_binding SET user_id = :userId, provider = :provider, open_id = :openId,
                    union_id = :unionId, nickname = :nickname, avatar = :avatar, access_token = :accessToken,
                    refresh_token = :refreshToken, expires_at = :expiresAt, bound_at = :boundAt, updated_at = :updatedAt
                WHERE id = :id AND deleted = FALSE
                """, values);
        }
        if (affected != 1) {
            throw new IllegalStateException("OAuth binding was not saved");
        }
        return converter.toEntity(row);
    }

    @Override
    public Optional<UserOAuthBinding> findByProviderAndOpenId(String provider, String openId) {
        return queries.sql("SELECT * FROM upms_user_oauth_binding WHERE deleted = FALSE AND provider = :provider AND"
                        + " open_id = :open_id")
                .param("provider", provider)
                .param("open_id", openId)
                .query(UserOAuthBindingDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public List<UserOAuthBinding> findByUserId(String userId) {
        return queries
                .sql("SELECT * FROM upms_user_oauth_binding WHERE deleted = FALSE AND user_id = :user_id")
                .param("user_id", userId)
                .query(UserOAuthBindingDO.class)
                .list()
                .stream()
                .map(converter::toEntity)
                .toList();
    }

    @Override
    public Optional<UserOAuthBinding> findByUserIdAndProvider(String userId, String provider) {
        return queries.sql("SELECT * FROM upms_user_oauth_binding WHERE deleted = FALSE AND user_id = :user_id AND"
                        + " provider = :provider")
                .param("user_id", userId)
                .param("provider", provider)
                .query(UserOAuthBindingDO.class)
                .optional()
                .map(converter::toEntity);
    }

    @Override
    public void delete(String id) {
        deleteWhere("id = :id", params().addValue("id", id));
    }

    @Override
    public void deleteByUserIdAndProvider(String userId, String provider) {
        deleteWhere(
                "user_id = :userId AND provider = :provider",
                params().addValue("userId", userId).addValue("provider", provider));
    }

    private void deleteWhere(String predicate, MapSqlParameterSource params) {
        jdbc.update(
                "UPDATE upms_user_oauth_binding SET deleted = TRUE, updated_at = :now WHERE deleted = FALSE AND "
                        + predicate,
                params.addValue("now", LocalDateTime.now(clock)));
    }

    private MapSqlParameterSource params() {
        return new MapSqlParameterSource();
    }
}
