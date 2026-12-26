/*
 * Copyright (C) 2026 LoadUp Cloud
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
package io.github.loadup.modules.file.infrastructure.repository;

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.file.app.port.FileUploadPort;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** JDBC store for direct upload sessions and their maintenance state. */
public final class FileUploadStore implements FileUploadPort {
    private final DataSource source;
    private final JdbcClient jdbc;

    public FileUploadStore(DataSource source) {
        this.source = source;
        this.jdbc = JdbcClient.create(source);
    }

    public void requireBusinessTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.hasResource(source)) {
            throw new CommonException(CommonResultCodeEnum.INVALID_STATE);
        }
        var connection = DataSourceUtils.getConnection(source);
        try {
            if (connection.getAutoCommit()) {
                throw new CommonException(CommonResultCodeEnum.INVALID_STATE);
            }
        } catch (SQLException failure) {
            throw new CommonException(CommonResultCodeEnum.SYS_ERROR, failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, source);
        }
    }

    public void insert(Upload upload, LocalDateTime now) {
        jdbc.sql("""
            INSERT INTO file_upload
                (id, owner_id, filename, content_type, file_size, multipart_id, expires_at_ms,
                 status, temp_cleaned, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', FALSE, ?, ?)
            """)
                .params(Arrays.asList(
                        upload.id(),
                        upload.owner(),
                        upload.filename(),
                        upload.contentType(),
                        upload.size(),
                        upload.multipartId(),
                        upload.expiresAt().toEpochMilli(),
                        now,
                        now))
                .update();
    }

    public Optional<Upload> lock(String id) {
        return lock(id, null);
    }

    public Optional<Upload> lockClaim(String id, String token) {
        return lock(id, token);
    }

    private Optional<Upload> lock(String id, String token) {
        String predicate = token == null ? "" : " AND maintenance_token = ?";
        return jdbc.sql("""
            SELECT id, owner_id, filename, content_type, file_size, multipart_id, expires_at_ms,
                   status, reference_type, reference_id, temp_cleaned
            FROM file_upload WHERE id = ?
            """ + predicate + " FOR UPDATE")
                .params(token == null ? List.of(id) : List.of(id, token))
                .query((rs, _) -> new Upload(
                        rs.getString("id"),
                        rs.getString("owner_id"),
                        rs.getString("filename"),
                        rs.getString("content_type"),
                        rs.getLong("file_size"),
                        rs.getString("multipart_id"),
                        Instant.ofEpochMilli(rs.getLong("expires_at_ms")),
                        Status.valueOf(rs.getString("status")),
                        rs.getString("reference_type"),
                        rs.getString("reference_id"),
                        rs.getBoolean("temp_cleaned")))
                .optional();
    }

    @Override
    public boolean claimCompletion(String id, String token, LocalDateTime now, LocalDateTime until) {
        requireBusinessTransaction();
        return jdbc.sql("""
            UPDATE file_upload SET maintenance_token = ?, maintenance_until = ?
            WHERE id = ? AND status = 'OPEN' AND temp_cleaned = FALSE
              AND (maintenance_until IS NULL OR maintenance_until <= ?)
            """).params(token, until, id, now).update() == 1;
    }

    @Override
    public void releaseCompletion(String id, String token) {
        jdbc.sql("""
            UPDATE file_upload SET maintenance_token = NULL, maintenance_until = NULL
            WHERE id = ? AND status = 'OPEN' AND maintenance_token = ?
            """).params(id, token).update();
    }

    public void ready(String id, LocalDateTime now) {
        jdbc.sql("""
            UPDATE file_upload SET status = 'READY', updated_at = ?, maintenance_token = NULL,
                maintenance_until = NULL WHERE id = ? AND status = 'OPEN'
            """)
                .params(now, id)
                .update();
    }

    public void queue(String id, String type, String referenceId, LocalDateTime now) {
        jdbc.sql("""
            UPDATE file_upload SET status = 'QUEUED', reference_type = ?, reference_id = ?, updated_at = ?
            WHERE id = ?
            """).params(type, referenceId, now, id).update();
    }

    public List<String> attachments(String owner, String type, String referenceId) {
        return jdbc.sql("""
            SELECT id FROM file_upload
            WHERE owner_id = ? AND reference_type = ? AND reference_id = ?
            ORDER BY id
            """)
                .params(owner, type, referenceId)
                .query(String.class)
                .list();
    }

    public List<String> queued(LocalDateTime now, int limit) {
        return jdbc.sql("""
            SELECT id FROM file_upload WHERE status = 'QUEUED'
              AND (retry_at IS NULL OR retry_at <= ?)
              AND (maintenance_until IS NULL OR maintenance_until <= ?)
            ORDER BY updated_at, id LIMIT ?
            """).params(now, now, limit).query(String.class).list();
    }

    public List<String> expired(Instant cutoff, LocalDateTime now, int limit) {
        return jdbc.sql("""
            SELECT id FROM file_upload WHERE status <> 'QUEUED' AND expires_at_ms <= ?
              AND temp_cleaned = FALSE AND (retry_at IS NULL OR retry_at <= ?)
              AND (maintenance_until IS NULL OR maintenance_until <= ?)
            ORDER BY expires_at_ms, id LIMIT ?
            """)
                .params(cutoff.toEpochMilli(), now, now, limit)
                .query(String.class)
                .list();
    }

    public Optional<Upload> claimMaintenance(
            String id, boolean publishing, Instant cutoff, String token, LocalDateTime now, LocalDateTime until) {
        requireBusinessTransaction();
        int changed = jdbc.sql("""
            UPDATE file_upload SET maintenance_token = ?, maintenance_until = ?
            WHERE id = ? AND temp_cleaned = FALSE
                AND (retry_at IS NULL OR retry_at <= ?)
                AND (maintenance_until IS NULL OR maintenance_until <= ?)
                AND ((? = TRUE AND status = 'QUEUED')
                    OR (? = FALSE AND status <> 'QUEUED' AND expires_at_ms <= ?))
            """)
                .params(token, until, id, now, now, publishing, publishing, cutoff.toEpochMilli())
                .update();
        return changed == 1 ? lockClaim(id, token) : Optional.empty();
    }

    /** The caller holds the current maintenance claim in its transaction. */
    public void finishArchive(String id, Status status, LocalDateTime now) {
        jdbc.sql("""
            UPDATE file_upload SET status = ?, retry_at = NULL, updated_at = ?,
                maintenance_token = NULL, maintenance_until = NULL
            WHERE id = ?
            """).params(status.name(), now, id).update();
    }

    /** The caller holds the current maintenance claim in its transaction. */
    public void cleaned(Upload upload, LocalDateTime now) {
        if (upload.status() == Status.OPEN || upload.status() == Status.READY) {
            jdbc.sql("DELETE FROM file_upload WHERE id = ?").params(upload.id()).update();
            return;
        }
        jdbc.sql("""
            UPDATE file_upload SET temp_cleaned = TRUE, retry_at = NULL, updated_at = ?,
                maintenance_token = NULL, maintenance_until = NULL
            WHERE id = ?
            """).params(now, upload.id()).update();
    }

    public void retryLater(String id, String token, LocalDateTime retryAt, LocalDateTime now) {
        jdbc.sql("""
            UPDATE file_upload SET retry_at = ?, updated_at = ?,
                maintenance_token = NULL, maintenance_until = NULL
            WHERE id = ? AND maintenance_token = ?
            """).params(retryAt, now, id, token).update();
    }
}
