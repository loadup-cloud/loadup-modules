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

public final class FileUploadStore {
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
                     status, temp_cleaned, created_at, updated_at, deleted)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', FALSE, ?, ?, FALSE)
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
        return jdbc.sql("""
                SELECT id, owner_id, filename, content_type, file_size, multipart_id, expires_at_ms,
                       status, reference_type, reference_id, temp_cleaned
                FROM file_upload WHERE id = ? AND deleted = FALSE FOR UPDATE
                """)
                .param(id)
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

    public void ready(String id, LocalDateTime now) {
        jdbc.sql("UPDATE file_upload SET status = 'READY', updated_at = ? WHERE id = ?")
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
                WHERE owner_id = ? AND reference_type = ? AND reference_id = ? AND deleted = FALSE
                ORDER BY id
                """)
                .params(owner, type, referenceId)
                .query(String.class)
                .list();
    }

    public List<String> queued(LocalDateTime now, int limit) {
        return jdbc.sql("""
                SELECT id FROM file_upload WHERE status = 'QUEUED' AND deleted = FALSE
                  AND (retry_at IS NULL OR retry_at <= ?)
                ORDER BY updated_at, id LIMIT ?
                """).params(now, limit).query(String.class).list();
    }

    public List<String> expired(Instant cutoff, LocalDateTime now, int limit) {
        return jdbc.sql("""
                SELECT id FROM file_upload WHERE status <> 'QUEUED' AND expires_at_ms <= ?
                  AND temp_cleaned = FALSE AND deleted = FALSE AND (retry_at IS NULL OR retry_at <= ?)
                ORDER BY expires_at_ms, id LIMIT ?
                """)
                .params(cutoff.toEpochMilli(), now, limit)
                .query(String.class)
                .list();
    }

    public void archived(String id, LocalDateTime now) {
        jdbc.sql("UPDATE file_upload SET status = 'ARCHIVED', retry_at = NULL, updated_at = ? WHERE id = ?")
                .params(now, id)
                .update();
    }

    public void cleaned(Upload upload, LocalDateTime now) {
        jdbc.sql(
                        "UPDATE file_upload SET deleted = ?, temp_cleaned = TRUE, retry_at = NULL, updated_at = ? WHERE id = ?")
                .params(upload.status() != Status.ARCHIVED, now, upload.id())
                .update();
    }

    public void retryLater(String id, boolean publishing, LocalDateTime retryAt, LocalDateTime now) {
        jdbc.sql("""
                UPDATE file_upload SET retry_at = ?, updated_at = ?
                WHERE id = ? AND (status = 'QUEUED') = ? AND temp_cleaned = FALSE AND deleted = FALSE
                """).params(retryAt, now, id, publishing).update();
    }

    public enum Status {
        OPEN,
        READY,
        QUEUED,
        ARCHIVED
    }

    public record Upload(
            String id,
            String owner,
            String filename,
            String contentType,
            long size,
            String multipartId,
            Instant expiresAt,
            Status status,
            String referenceType,
            String referenceId,
            boolean tempCleaned) {}
}
