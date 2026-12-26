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
package io.github.loadup.modules.file.infrastructure.repository;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.file.client.error.FileResultCodeEnum;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** File resource gateway backed by JDBC. */
public class FileResourceGatewayImpl implements FileResourceGateway {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public FileResourceGatewayImpl(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private static FileResource file(ResultSet rs, int index) throws SQLException {
        return new FileResource(
                rs.getString("id"),
                rs.getString("owner_id"),
                rs.getString("storage_id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                rs.getLong("content_length"),
                rs.getString("provider"),
                rs.getString("state"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    @Override
    public void insert(FileResource file) {
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.update(
                """
                INSERT INTO file_resource
                    (id, owner_id, storage_id, filename, content_type, content_length, provider, state,
                     created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                file.id(),
                file.ownerId(),
                file.storageId(),
                file.filename(),
                file.contentType(),
                file.size(),
                file.provider(),
                file.state(),
                file.createdAt() == null ? now : file.createdAt(),
                now);
    }

    @Override
    public void finishUpload(FileResource file) {
        if (jdbc.update("""
            UPDATE file_resource SET state = ?, updated_at = ?
            WHERE id = ? AND storage_id = ? AND provider = ? AND state = 'UPLOADING'
            """, file.state(), LocalDateTime.now(clock), file.id(), file.storageId(), file.provider())
                != 1) {
            throw new CommonException(FileResultCodeEnum.FILE_NOT_FOUND);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishStaged(String id, String owner) {
        if (jdbc.update("""
            UPDATE file_resource SET state = 'ACTIVE', updated_at = ?
            WHERE id = ? AND owner_id = ? AND state = 'STAGED'
            """, LocalDateTime.now(clock), id, owner) != 1) {
            throw new CommonException(FileResultCodeEnum.FILE_NOT_FOUND);
        }
    }

    @Override
    public List<String> staleOutputs(int limit) {
        return jdbc.queryForList("""
            SELECT id FROM file_resource WHERE state IN ('STAGED', 'UPLOADING') AND updated_at < ?
            ORDER BY updated_at, id LIMIT ?
            """, String.class, LocalDateTime.now(clock).minusHours(24), limit);
    }

    @Override
    public boolean discardStaged(String id) {
        var now = LocalDateTime.now(clock);
        return jdbc.update("""
            UPDATE file_resource SET state = 'PENDING_DELETE', updated_at = ?
            WHERE id = ? AND state IN ('STAGED', 'UPLOADING') AND updated_at < ?
            """, now, id, now.minusHours(24)) == 1;
    }

    @Override
    public Optional<FileResource> find(String id) {
        return jdbc.query("SELECT * FROM file_resource WHERE id = ?", FileResourceGatewayImpl::file, id).stream()
                .findFirst();
    }

    @Override
    public Optional<FileResource> lock(String id) {
        var dataSource = jdbc.getDataSource();
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || dataSource == null
                || !TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("File lock requires a writable transaction on its data source");
        }
        return jdbc
                .query("SELECT * FROM file_resource WHERE id = ? FOR UPDATE", FileResourceGatewayImpl::file, id)
                .stream()
                .findFirst();
    }

    @Override
    public PageResult<FileResource> list(String owner, int page, int size) {
        String predicate = " FROM file_resource WHERE owner_id = ? AND state = 'ACTIVE'";
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + predicate, Long.class, owner);
        var records = jdbc.query(
                "SELECT *" + predicate + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                FileResourceGatewayImpl::file,
                owner,
                size,
                (long) (page - 1) * size);
        return new PageResult<>(records, total == null ? 0 : total, page, size);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markPending(String id) {
        lock(id).filter(file -> "ACTIVE".equals(file.state()))
                .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_NOT_FOUND));
        if (countReferences(id) > 0) {
            throw new CommonException(FileResultCodeEnum.FILE_IS_REFERENCED_BY_A_BUSINESS_OBJECT);
        }
        int changed = jdbc.update(
                "UPDATE file_resource SET state = 'PENDING_DELETE', updated_at = ? "
                        + "WHERE id = ? AND state = 'ACTIVE'",
                LocalDateTime.now(clock),
                id);
        if (changed != 1) {
            throw new CommonException(FileResultCodeEnum.FILE_NOT_FOUND);
        }
    }

    @Override
    public void markDeleted(String id) {
        int changed = jdbc.update(
                "UPDATE file_resource SET state = 'DELETED', updated_at = ? "
                        + "WHERE id = ? AND state = 'PENDING_DELETE'",
                LocalDateTime.now(clock),
                id);
        if (changed == 0
                && find(id).filter(file -> "DELETED".equals(file.state())).isPresent()) {
            return;
        }
        if (changed != 1) {
            throw new CommonException(FileResultCodeEnum.FILE_IS_NOT_PENDING_DELETION);
        }
    }

    @Override
    public void deferDeletion(String id) {
        jdbc.update(
                "UPDATE file_resource SET updated_at = ? WHERE id = ? AND state = 'PENDING_DELETE'",
                LocalDateTime.now(clock),
                id);
    }

    @Override
    public List<FileResource> pending(int limit) {
        return jdbc.query("""
                SELECT * FROM file_resource WHERE state = 'PENDING_DELETE'
                ORDER BY updated_at ASC, id ASC LIMIT ?
                """, FileResourceGatewayImpl::file, limit);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void addReference(FileReference ref) {
        FileResource parent = lock(ref.fileId())
                .filter(file -> "ACTIVE".equals(file.state()))
                .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);
        // Raw JDBC keeps file references in the same local transaction as their owning business rows.
        jdbc.update(
                """
                INSERT INTO file_resource_reference (id, file_id, reference_type, reference_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                ref.id(),
                parent.id(),
                ref.referenceType(),
                ref.referenceId(),
                ref.createdAt() == null ? now : ref.createdAt(),
                now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeReference(String file, String type, String id) {
        lock(file)
                .filter(parent -> "ACTIVE".equals(parent.state()))
                .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_NOT_FOUND));
        jdbc.update(
                "DELETE FROM file_resource_reference WHERE file_id = ? "
                        + "AND reference_type = ? AND reference_id = ?",
                file,
                type,
                id);
    }

    @Override
    public long countReferences(String file) {
        Long count =
                jdbc.queryForObject("SELECT COUNT(*) FROM file_resource_reference WHERE file_id = ?", Long.class, file);
        return count == null ? 0L : count;
    }

    @Override
    public List<FileReference> references(String file) {
        return jdbc.query(
                """
                SELECT id, file_id, reference_type, reference_id, created_at
                FROM file_resource_reference WHERE file_id = ?
                ORDER BY created_at, id
                """,
                (rs, index) -> new FileReference(
                        rs.getString("id"),
                        rs.getString("file_id"),
                        rs.getString("reference_type"),
                        rs.getString("reference_id"),
                        rs.getObject("created_at", LocalDateTime.class)),
                file);
    }
}
