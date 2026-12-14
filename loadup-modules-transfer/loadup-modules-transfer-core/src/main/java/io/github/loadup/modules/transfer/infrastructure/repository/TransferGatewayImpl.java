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
package io.github.loadup.modules.transfer.infrastructure.repository;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.modules.transfer.client.error.TransferResultCodeEnum;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import io.github.loadup.modules.transfer.infrastructure.dataobject.TransferTaskRow;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Transfer gateway backed by JDBC. */
public class TransferGatewayImpl implements TransferGateway {
    private final JdbcTemplate jdbc;
    private final IdGenerator ids;
    private final Clock clock;

    public TransferGatewayImpl(JdbcTemplate jdbc, IdGenerator ids, Clock clock) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.clock = clock;
    }

    private static TransferTask task(TransferTaskRow row) {
        return new TransferTask(
                row.getId(),
                row.getOwnerId(),
                TransferKind.valueOf(row.getKind()),
                row.getHandlerKey(),
                row.getSourceFileId(),
                row.getResultFileId(),
                TransferStatus.valueOf(row.getStatus()),
                row.getProcessedCount(),
                row.getTotalCount(),
                row.getErrorMessage(),
                row.getCreatedAt(),
                row.getStartedAt(),
                row.getFinishedAt(),
                row.getExecutionGeneration(),
                row.getUpdatedAt());
    }

    @Override
    @Transactional
    public void insert(TransferTask task, Map<String, String> values) {
        LocalDateTime now = LocalDateTime.now(clock);
        int inserted = jdbc.update(
                """
                INSERT INTO transfer_task (id, owner_id, kind, handler_key, source_file_id, result_file_id,
                    status, processed_count, total_count, error_message, created_at, started_at, finished_at, updated_at, deleted)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE)
                """,
                task.id(),
                task.ownerId(),
                task.kind().name(),
                task.handlerKey(),
                task.sourceFileId(),
                task.resultFileId(),
                task.status().name(),
                task.processedCount(),
                task.totalCount(),
                task.errorMessage(),
                task.createdAt() == null ? now : task.createdAt(),
                task.startedAt(),
                task.finishedAt(),
                now);
        if (inserted != 1) {
            throw new IllegalStateException("Unexpected transfer insert count");
        }
        for (var entry : values.entrySet()) {
            int count = jdbc.update("""
                INSERT INTO transfer_task_option (id, task_id, option_name, option_value, created_at, updated_at, deleted)
                VALUES (?, ?, ?, ?, ?, ?, FALSE)
                """, ids.generate(), task.id(), entry.getKey(), entry.getValue(), now, now);
            if (count != 1) {
                throw new IllegalStateException("Unexpected transfer option insert count");
            }
        }
    }

    @Override
    public List<String> waitingSources(int limit) {
        if (limit < 1 || limit > 100) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        return jdbc.query(
                "SELECT id FROM transfer_task WHERE status = 'WAITING_SOURCE' AND deleted = FALSE "
                        + "ORDER BY updated_at ASC, created_at ASC, id ASC LIMIT ?",
                (resultSet, rowNumber) -> resultSet.getString("id"),
                limit);
    }

    @Override
    public boolean recordSourceCheck(String id, String source, TransferStatus next) {
        LocalDateTime now = LocalDateTime.now(clock);
        boolean failed = next == TransferStatus.SOURCE_FAILED;
        return jdbc.update(
                        """
                        UPDATE transfer_task SET status = ?, error_message = ?, finished_at = ?, updated_at = ?
                        WHERE id = ? AND source_file_id = ? AND status = 'WAITING_SOURCE' AND deleted = FALSE
                        """,
                        next.name(),
                        failed ? "Source file could not be archived" : null,
                        failed ? now : null,
                        now,
                        id,
                        source)
                == 1;
    }

    @Override
    public boolean replaceFailedSource(String id, String expectedSource, String source, TransferStatus next) {
        return jdbc.update("""
            UPDATE transfer_task SET source_file_id = ?, status = ?, error_message = NULL,
                finished_at = NULL, updated_at = ?
            WHERE id = ? AND source_file_id = ? AND status = 'SOURCE_FAILED' AND deleted = FALSE
            """, source, next.name(), LocalDateTime.now(clock), id, expectedSource) == 1;
    }

    /** Internal bootstrap lookup; user-facing callers verify ownership. */
    @Override
    public Optional<TransferTask> find(String id) {
        return jdbc
                .query(
                        "SELECT id, owner_id, kind, handler_key, source_file_id, result_file_id, status,"
                                + " processed_count, total_count, error_message, created_at, started_at, finished_at,"
                                + " execution_generation, updated_at FROM transfer_task WHERE id = ? AND deleted = FALSE",
                        BeanPropertyRowMapper.newInstance(TransferTaskRow.class),
                        id)
                .stream()
                .findFirst()
                .map(TransferGatewayImpl::task);
    }

    @Override
    public PageResult<TransferTask> list(String owner, TransferKind kind, TransferStatus status, int page, int size) {
        var where = new StringBuilder("owner_id = :owner AND deleted = FALSE");
        var args = new ArrayList<Object>();
        args.add(owner);
        if (kind != null) {
            where.append(" AND kind = :kind");
            args.add(kind.name());
        }
        if (status != null) {
            where.append(" AND status = :status");
            args.add(status.name());
        }
        String predicate =
                where.toString().replace(":owner", "?").replace(":kind", "?").replace(":status", "?");
        long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM transfer_task WHERE " + predicate, Long.class, args.toArray());
        args.add(size);
        args.add((long) (page - 1) * size);
        var rows = jdbc.query(
                "SELECT id, owner_id, kind, handler_key, source_file_id, result_file_id, status, processed_count,"
                        + " total_count, error_message, created_at, started_at, finished_at, execution_generation,"
                        + " updated_at FROM transfer_task WHERE " + predicate
                        + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                BeanPropertyRowMapper.newInstance(TransferTaskRow.class),
                args.toArray());
        return new PageResult<>(rows.stream().map(TransferGatewayImpl::task).toList(), total, page, size);
    }

    @Override
    public Map<String, String> options(String id) {
        Map<String, String> result = new LinkedHashMap<>();
        jdbc.query(
                "SELECT option_name, option_value FROM transfer_task_option "
                        + "WHERE task_id = ? AND deleted = FALSE ORDER BY option_name ASC",
                resultSet -> {
                    result.put(resultSet.getString("option_name"), resultSet.getString("option_value"));
                },
                id);
        return Map.copyOf(result);
    }

    @Override
    public void bind(String id, long generation, String queueId) {
        if (jdbc.update("""
            UPDATE transfer_task SET queue_task_id = ?, execution_generation = ?
            WHERE id = ? AND status = 'QUEUED' AND deleted = FALSE AND execution_generation = ?
            """, queueId, generation, id, generation - 1) != 1) {
            throw new IllegalStateException("Transfer generation changed");
        }
    }

    private static final String EXECUTION_COLUMNS =
            "id, queue_task_id, execution_generation, execution_epoch, status, checkpoint FROM transfer_task";

    private static Execution execution(ResultSet resultSet, int rowNumber) throws SQLException {
        return new Execution(
                resultSet.getString(1),
                resultSet.getString(2),
                resultSet.getLong(3),
                resultSet.getLong(4),
                TransferStatus.valueOf(resultSet.getString(5)),
                resultSet.getString(6));
    }

    @Override
    public Execution lockExecution(String id) {
        return jdbc.queryForObject(
                "SELECT " + EXECUTION_COLUMNS + " WHERE id = ? AND deleted = FALSE FOR UPDATE",
                TransferGatewayImpl::execution,
                id);
    }

    @Override
    public List<Execution> stalled(LocalDateTime before, int limit) {
        return jdbc.query(
                "SELECT " + EXECUTION_COLUMNS
                        + " WHERE status IN ('QUEUED','RUNNING') AND deleted = FALSE AND updated_at < ?"
                        + " ORDER BY COALESCE(reconciled_at, updated_at), id LIMIT ?",
                TransferGatewayImpl::execution,
                before,
                limit);
    }

    @Override
    public Execution start(Execution execution) {
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = jdbc.update(
                """
                UPDATE transfer_task SET status = 'RUNNING', execution_epoch = execution_epoch + 1,
                    started_at = ?, error_message = NULL, updated_at = ?
                WHERE id = ? AND queue_task_id = ? AND execution_generation = ? AND execution_epoch = ?
                    AND status = 'QUEUED' AND deleted = FALSE
                """, now, now, execution.id(), execution.queueId(), execution.generation(), execution.epoch());
        if (updated != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
        return execution.claimed();
    }

    @Override
    public Execution resumeChunk(Execution execution) {
        int updated = jdbc.update(
                """
                UPDATE transfer_task SET execution_epoch = execution_epoch + 1, updated_at = ?
                WHERE id = ? AND queue_task_id = ? AND execution_generation = ? AND execution_epoch = ?
                    AND status = 'RUNNING' AND deleted = FALSE
                """,
                LocalDateTime.now(clock),
                execution.id(),
                execution.queueId(),
                execution.generation(),
                execution.epoch());
        if (updated != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
        return execution.claimed();
    }

    @Override
    public void checkpoint(Execution execution, String cursor) {
        if (jdbc.update(
                        """
            UPDATE transfer_task SET status = 'QUEUED', checkpoint = ?, updated_at = ?
            WHERE id = ? AND queue_task_id = ? AND execution_generation = ? AND execution_epoch = ?
                AND status = 'RUNNING' AND deleted = FALSE
            """,
                        cursor,
                        LocalDateTime.now(clock),
                        execution.id(),
                        execution.queueId(),
                        execution.generation(),
                        execution.epoch())
                != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
    }

    @Override
    public void checked(Execution execution) {
        jdbc.update("""
            UPDATE transfer_task SET reconciled_at = ?
            WHERE id = ? AND execution_generation = ? AND execution_epoch = ?
                AND status IN ('QUEUED','RUNNING') AND deleted = FALSE
            """, LocalDateTime.now(clock), execution.id(), execution.generation(), execution.epoch());
    }

    @Override
    public void review(Execution execution, String reason) {
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = execution.queueId() == null
                ? jdbc.update(
                        """
                        UPDATE transfer_task SET status = 'REVIEW_REQUIRED', error_message = ?, updated_at = ?
                        WHERE id = ? AND execution_generation = ? AND execution_epoch = ?
                            AND status = ? AND status IN ('QUEUED','RUNNING') AND deleted = FALSE
                            AND queue_task_id IS NULL
                        """,
                        reason,
                        now,
                        execution.id(),
                        execution.generation(),
                        execution.epoch(),
                        execution.status().name())
                : jdbc.update(
                        """
                        UPDATE transfer_task SET status = 'REVIEW_REQUIRED', error_message = ?, updated_at = ?
                        WHERE id = ? AND execution_generation = ? AND execution_epoch = ?
                            AND status = ? AND status IN ('QUEUED','RUNNING') AND deleted = FALSE
                            AND queue_task_id = ?
                        """,
                        reason,
                        now,
                        execution.id(),
                        execution.generation(),
                        execution.epoch(),
                        execution.status().name(),
                        execution.queueId());
        if (updated != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
    }

    @Override
    public void resolve(String id, long generation, String actor, String evidence, boolean completed) {
        var now = LocalDateTime.now(clock);
        String status = completed ? "SUCCEEDED" : "FAILED";
        if (jdbc.update("""
            UPDATE transfer_task SET status = ?, finished_at = ?, updated_at = ?, error_message = NULL
            WHERE id = ? AND execution_generation = ? AND status = 'REVIEW_REQUIRED' AND deleted = FALSE
            """, status, now, now, id, generation) != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
        jdbc.update("""
            INSERT INTO transfer_review (task_id, generation, operator_id, evidence, conclusion, reviewed_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """, id, generation, actor, evidence, status, now);
    }

    @Override
    public void progress(Execution execution, long processed, long total) {
        if (jdbc.update(
                        "UPDATE transfer_task SET processed_count = GREATEST(processed_count, ?), "
                                + "total_count = GREATEST(total_count, ?), updated_at = ? "
                                + "WHERE id = ? AND queue_task_id = ? AND execution_generation = ?"
                                + " AND execution_epoch = ? AND status = 'RUNNING' AND deleted = FALSE",
                        processed,
                        total,
                        LocalDateTime.now(clock),
                        execution.id(),
                        execution.queueId(),
                        execution.generation(),
                        execution.epoch())
                != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
    }

    @Override
    public void succeed(Execution execution, String file) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (jdbc.update(
                        "UPDATE transfer_task SET status = 'SUCCEEDED', result_file_id = ?, finished_at = ?, "
                                + "error_message = NULL, updated_at = ? WHERE id = ? AND queue_task_id = ?"
                                + " AND execution_generation = ? AND execution_epoch = ? AND status = 'RUNNING'"
                                + " AND deleted = FALSE",
                        file,
                        now,
                        now,
                        execution.id(),
                        execution.queueId(),
                        execution.generation(),
                        execution.epoch())
                != 1) {
            throw new CommonException(TransferResultCodeEnum.TRANSFER_TASK_IS_NO_LONGER_RUNNING);
        }
    }

    @Override
    public void fail(Execution execution, String message) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (jdbc.update(
                        "UPDATE transfer_task SET status = 'FAILED', error_message = ?, finished_at = ?, updated_at ="
                                + " ? WHERE id = ? AND queue_task_id = ? AND execution_generation = ?"
                                + " AND execution_epoch = ? AND status = 'RUNNING' AND deleted = FALSE",
                        message,
                        now,
                        now,
                        execution.id(),
                        execution.queueId(),
                        execution.generation(),
                        execution.epoch())
                != 1) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
    }

    @Override
    public boolean requeue(String id) {
        return jdbc.update(
                        "UPDATE transfer_task SET status = 'QUEUED', processed_count = 0, total_count = 0,"
                                + " result_file_id = NULL, error_message = NULL, started_at = NULL, finished_at = NULL,"
                                + " updated_at = ? WHERE id = ? AND status = 'FAILED' AND deleted = FALSE",
                        LocalDateTime.now(clock),
                        id)
                == 1;
    }
}
