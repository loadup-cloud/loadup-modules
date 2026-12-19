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
package io.github.loadup.modules.transfer.app.service;

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskLeaseGuard;
import io.github.loadup.components.task.TaskStatus;
import io.github.loadup.components.task.TaskSubmission;
import io.github.loadup.components.task.TaskTemplate;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.error.FileResultCodeEnum;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.transfer.app.config.TransferTaskProperties;
import io.github.loadup.modules.transfer.app.converter.TransferDTOConverter;
import io.github.loadup.modules.transfer.client.dto.TransferTaskDTO;
import io.github.loadup.modules.transfer.client.error.TransferResultCodeEnum;
import io.github.loadup.modules.transfer.client.facade.TransferTaskFacade;
import io.github.loadup.modules.transfer.client.query.TransferTaskPageQuery;
import io.github.loadup.modules.transfer.client.spi.ChunkedImportHandler;
import io.github.loadup.modules.transfer.client.spi.TransferContext;
import io.github.loadup.modules.transfer.client.spi.TransferHandler;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Default transfer facade that executes import and export tasks. */
public class TransferTaskService implements TransferTaskFacade {
    private static final String REF_TYPE = "transfer-task";
    private final Clock clock;
    private final IdGenerator ids;
    private final TransferDTOConverter converter;
    private final TransferGateway repository;
    private final FileResourceFacade files;
    private final FileUploadFacade uploads;
    private final Map<String, TransferHandler> handlers;
    private final TransferTaskProperties properties;
    private final TransactionTemplate transactions;

    private final TaskTemplate tasks;

    public TransferTaskService(
            TransferGateway repository,
            FileResourceFacade files,
            List<TransferHandler> handlers,
            TransferTaskProperties properties,
            TransferDTOConverter converter,
            Clock clock,
            IdGenerator ids,
            PlatformTransactionManager transactionManager,
            FileUploadFacade uploads,
            TaskTemplate tasks) {
        this.tasks = tasks;
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
        this.repository = repository;
        this.files = files;
        this.uploads = uploads;
        this.properties = properties;
        this.transactions = new TransactionTemplate(transactionManager);
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(
                        handler -> handler.kind().name() + ":" + handler.key(), Function.identity()));
    }

    private static Map<String, String> options(Map<String, String> options) {
        if (options == null) {
            return Map.of();
        }
        if (options.size() > 30) {
            throw new CommonException(TransferResultCodeEnum.TOO_MANY_TASK_OPTIONS);
        }
        options.forEach((key, value) -> {
            required(key, 64);
            if (!key.matches("[A-Za-z][A-Za-z0-9_.-]*")) {
                throw new CommonException(TransferResultCodeEnum.INVALID_OPTION_NAME);
            }
            if (value == null || value.length() > 1000) {
                throw new CommonException(TransferResultCodeEnum.INVALID_OPTION_VALUE);
            }
        });
        return Map.copyOf(options);
    }

    private static String required(String value, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        return value.trim();
    }

    @Override
    @Transactional
    public TransferTaskDTO submit(
            String ownerId,
            io.github.loadup.modules.transfer.client.enums.TransferKind kind,
            String handlerKey,
            String sourceFileId,
            Map<String, String> options) {
        return submit(ownerId, kind, handlerKey, sourceFileId, null, options);
    }

    @Override
    @Transactional
    public TransferTaskDTO submit(
            String ownerId,
            io.github.loadup.modules.transfer.client.enums.TransferKind kind,
            String handlerKey,
            String sourceFileId,
            String sourceUploadToken,
            Map<String, String> options) {
        String owner = required(ownerId, 64);
        if (kind == null) {
            throw new CommonException(TransferResultCodeEnum.KIND_IS_REQUIRED);
        }
        TransferHandler handler = handler(TransferKind.valueOf(kind.name()), handlerKey);
        Map<String, String> args = options(options);
        String source = null;
        boolean stagedSource = sourceUploadToken != null;
        String id = ids.generate();
        if (kind == io.github.loadup.modules.transfer.client.enums.TransferKind.IMPORT) {
            source = prepareSource(owner, id, sourceFileId, sourceUploadToken);
        } else if (sourceFileId != null || stagedSource) {
            throw new CommonException(TransferResultCodeEnum.EXPORT_SOURCE_FORBIDDEN);
        }
        TransferTask task = new TransferTask(
                id,
                owner,
                TransferKind.valueOf(handler.kind().name()),
                handler.key(),
                source,
                null,
                stagedSource ? TransferStatus.WAITING_SOURCE : TransferStatus.QUEUED,
                0,
                0,
                null,
                LocalDateTime.ofInstant(clock.instant(), clock.getZone()),
                null,
                null,
                0L,
                null);
        if (!stagedSource) {
            protectSource(task);
        }
        repository.insert(task, args);
        if (!stagedSource) {
            enqueue(id, 1);
            return converter.toDTO(repository.find(id).orElseThrow());
        }
        return converter.toDTO(task);
    }

    @Override
    public ImportSettings importSettings() {
        return new ImportSettings(uploads != null, properties.getMaxInputBytes());
    }

    private String prepareSource(String owner, String id, String sourceFileId, String sourceUploadToken) {
        if ((sourceFileId == null) == (sourceUploadToken == null)) {
            throw new CommonException(TransferResultCodeEnum.IMPORT_SOURCE_REQUIRED);
        }
        if (sourceUploadToken == null) {
            String source = required(sourceFileId, 64);
            checkInputSize(files.get(source, owner, false).size());
            return source;
        }
        if (uploads == null) {
            throw new CommonException(TransferResultCodeEnum.DIRECT_UPLOAD_UNAVAILABLE);
        }
        String source = required(sourceUploadToken, 64);
        checkInputSize(uploads.status(owner, source).size());
        uploads.archive(owner, source, REF_TYPE, id);
        return source;
    }

    private void checkInputSize(long size) {
        if (size > properties.getMaxInputBytes()) {
            throw new CommonException(TransferResultCodeEnum.SOURCE_FILE_EXCEEDS_IMPORT_LIMIT);
        }
    }

    public TransferTaskDTO get(String id, String actorId, boolean admin) {
        return converter.toDTO(requireTask(id, actorId, admin));
    }

    private TransferTask requireTask(String id, String actorId, boolean admin) {
        TransferTask task = repository
                .find(required(id, 64))
                .orElseThrow(() -> new CommonException(TransferResultCodeEnum.TASK_NOT_FOUND));
        if (!admin && !task.ownerId().equals(actorId)) {
            throw new CommonException(TransferResultCodeEnum.TASK_NOT_FOUND);
        }
        return task;
    }

    @Override
    public PageDTO<TransferTaskDTO> list(String actorId, boolean admin, TransferTaskPageQuery query) {
        String ownerId = query.ownerId();
        String owner = admin && ownerId != null && !ownerId.isBlank() ? required(ownerId, 64) : required(actorId, 64);
        TransferKind kind =
                query.kind() == null ? null : TransferKind.valueOf(query.kind().name());
        TransferStatus status = query.status() == null
                ? null
                : TransferStatus.valueOf(query.status().name());
        return converter.toPageDTO(repository.list(owner, kind, status, query.page(), query.size()));
    }

    @Override
    @Transactional
    public TransferTaskDTO retry(String id, String actorId, boolean admin) {
        return retry(id, actorId, admin, null, null);
    }

    @Override
    @Transactional
    public TransferTaskDTO retry(
            String id, String actorId, boolean admin, String sourceFileId, String sourceUploadToken) {
        TransferTask task = requireTask(id, actorId, admin);
        if (task.status() == TransferStatus.SOURCE_FAILED) {
            String source = prepareSource(task.ownerId(), task.id(), sourceFileId, sourceUploadToken);
            var next = sourceUploadToken == null ? TransferStatus.QUEUED : TransferStatus.WAITING_SOURCE;
            if (!repository.replaceFailedSource(task.id(), task.sourceFileId(), source, next)) {
                throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
            }
            var replaced = resetTask(task, source, next);
            if (next == TransferStatus.QUEUED) {
                protectSource(replaced);
                enqueue(task.id(), task.executionGeneration() + 1);
            }
            return converter.toDTO(replaced);
        }
        if (sourceFileId != null || sourceUploadToken != null) {
            throw new CommonException(TransferResultCodeEnum.TASK_NOT_DISPATCHABLE);
        }
        if (task.status() != TransferStatus.FAILED && task.status() != TransferStatus.QUEUED) {
            throw new CommonException(TransferResultCodeEnum.TASK_NOT_DISPATCHABLE);
        }
        if (task.status() == TransferStatus.QUEUED) {
            return converter.toDTO(task);
        }
        if (task.sourceFileId() != null) {
            files.get(task.sourceFileId(), task.ownerId(), false);
        }
        if (!repository.requeue(task.id())) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
        protectSource(task);
        enqueue(task.id(), task.executionGeneration() + 1);
        return converter.toDTO(resetTask(task, task.sourceFileId(), TransferStatus.QUEUED));
    }

    private static TransferTask resetTask(TransferTask task, String source, TransferStatus status) {
        return new TransferTask(
                task.id(),
                task.ownerId(),
                task.kind(),
                task.handlerKey(),
                source,
                null,
                status,
                0,
                0,
                null,
                task.createdAt(),
                null,
                null,
                task.executionGeneration() + (status == TransferStatus.QUEUED ? 1 : 0),
                null);
    }

    private void enqueue(String id, long generation) {
        String queueId = tasks.submit(TaskSubmission.immediate("transfer.execute", id + ":" + generation, id));
        repository.bind(id, generation, queueId);
    }

    @Override
    @Transactional
    public TransferTaskDTO resolve(
            String id, long generation, String actor, boolean admin, String evidence, boolean completed) {
        if (!admin) {
            throw new CommonException(TransferResultCodeEnum.TASK_NOT_FOUND);
        }
        var task = requireTask(id, actor, true);
        if (completed && task.kind() == TransferKind.EXPORT && task.resultFileId() == null) {
            throw new CommonException(TransferResultCodeEnum.TASK_HAS_NO_RESULT_FILE);
        }
        repository.resolve(task.id(), generation, required(actor, 64), required(evidence, 500), completed);
        releaseSource(task);
        return converter.toDTO(repository.find(task.id()).orElseThrow());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void reconcile() {
        if (uploads != null) {
            prepareArchivedSources();
        }
        for (var candidate :
                repository.stalled(LocalDateTime.now(clock).minusMinutes(5), properties.getDispatchBatchSize())) {
            transactions.executeWithoutResult(status -> {
                if (candidate.queueId() != null) {
                    var queue = tasks.find(candidate.queueId());
                    if (queue.isPresent()
                            && (queue.get().status() == TaskStatus.PENDING
                                    || queue.get().status() == TaskStatus.RUNNING)) {
                        repository.checked(candidate);
                        return;
                    }
                }
                if (candidate.equals(repository.lockExecution(candidate.id()))) {
                    repository.review(candidate, "Queue unavailable or exhausted");
                }
            });
        }
    }

    private void prepareArchivedSources() {
        for (String id : repository.waitingSources(properties.getDispatchBatchSize())) {
            try {
                var task = repository.find(id).orElse(null);
                if (task != null && task.status() == TransferStatus.WAITING_SOURCE) {
                    var next = sourceStatus(task);
                    transactions.executeWithoutResult(status -> {
                        if (repository.recordSourceCheck(id, task.sourceFileId(), next)
                                && next == TransferStatus.QUEUED) {
                            enqueue(id, task.executionGeneration() + 1);
                        }
                    });
                }
            } catch (RuntimeException failure) {
                LogUtil.warn(
                        TransferTaskService.class,
                        "Transfer source check failed taskId={} type={}",
                        id,
                        failure.getClass().getSimpleName());
            }
        }
    }

    private TransferStatus sourceStatus(TransferTask task) {
        try {
            return switch (uploads.status(task.ownerId(), task.sourceFileId()).state()) {
                case "ARCHIVED" -> TransferStatus.QUEUED;
                case "ARCHIVE_FAILED", "EXPIRED" -> TransferStatus.SOURCE_FAILED;
                default -> TransferStatus.WAITING_SOURCE;
            };
        } catch (RuntimeException failure) {
            if (failure instanceof CommonException common
                    && common.getResultCode() == FileResultCodeEnum.FILE_NOT_FOUND) {
                return TransferStatus.SOURCE_FAILED;
            }
            LogUtil.warn(
                    TransferTaskService.class,
                    "Unable to read transfer source status taskId={} type={}",
                    task.id(),
                    failure.getClass().getSimpleName());
            return TransferStatus.WAITING_SOURCE;
        }
    }

    private record Claimed(TransferTask task, TransferGateway.Execution execution) {}

    public void execute(TaskExecution event, TaskLeaseGuard guard) throws Exception {
        String id = event.payload();
        Claimed claimed = transactions.execute(status -> {
            guard.lock();
            var execution = repository.lockExecution(id);
            if (!event.id().equals(execution.queueId())
                    || (execution.status() != TransferStatus.QUEUED && execution.status() != TransferStatus.RUNNING)) {
                return null;
            }
            var current = repository.find(id).orElseThrow();
            if (execution.status() == TransferStatus.RUNNING) {
                if (current.kind() != TransferKind.IMPORT
                        || !(handler(current.kind(), current.handlerKey()) instanceof ChunkedImportHandler)) {
                    repository.review(execution, "Previous worker interrupted during file processing");
                    return null;
                }
                return new Claimed(current, repository.resumeChunk(execution));
            }
            return new Claimed(current, repository.start(execution));
        });
        if (claimed == null) {
            return;
        }
        TransferTask task = claimed.task();
        TransferGateway.Execution execution = claimed.execution();
        Path output = null;
        String uploadedId = null;
        TransferHandler handler = handler(task.kind(), task.handlerKey());
        try {
            TransferContext ctx = new TransferContext(
                    task.id(),
                    task.ownerId(),
                    repository.options(id),
                    (processed, total) -> report(execution, guard, processed, total));
            if (task.kind() == TransferKind.IMPORT && handler instanceof ChunkedImportHandler chunked) {
                String cursor =
                        transactions.execute(status -> fence(execution, guard).checkpoint());
                ChunkedImportHandler.Chunk chunk;
                try (var input = files.download(task.sourceFileId(), task.ownerId(), false)) {
                    chunk = chunked.prepare(ctx, input.content(), cursor);
                }
                transactions.executeWithoutResult(status -> {
                    var locked = fence(execution, guard);
                    if (!java.util.Objects.equals(cursor, locked.checkpoint())
                            || (cursor != null && cursor.equals(chunk.nextCheckpoint()))) {
                        throw new IllegalStateException("Invalid checkpoint transition");
                    }
                    chunk.write().run();
                    fence(execution, guard);
                    if (chunk.nextCheckpoint() == null) {
                        repository.succeed(execution, null);
                        releaseSource(task);
                    } else {
                        repository.checkpoint(execution, chunk.nextCheckpoint());
                        enqueue(id, execution.generation() + 1);
                    }
                });
                return;
            }
            output = Files.createTempFile("loadup-transfer-", ".tmp");
            try (FileDownload source = task.kind() == TransferKind.IMPORT
                            ? files.download(task.sourceFileId(), task.ownerId(), false)
                            : null;
                    OutputStream sink =
                            new BoundedOutputStream(Files.newOutputStream(output), properties.getMaxOutputBytes())) {
                handler.process(ctx, source == null ? InputStream.nullInputStream() : source.content(), sink);
            }
            long length = Files.size(output);
            if (task.kind() == TransferKind.EXPORT || length > 0) {
                try (InputStream generated = Files.newInputStream(output)) {
                    uploadedId = files.upload(
                                    task.ownerId(),
                                    handler.outputFilename(),
                                    handler.outputContentType(),
                                    length,
                                    generated)
                            .id();
                }
            }
            String resultFileId = uploadedId;
            transactions.executeWithoutResult(status -> {
                fence(execution, guard);
                repository.succeed(execution, resultFileId);
                releaseSource(task);
            });
        } catch (Exception failure) {
            if (handler instanceof ChunkedImportHandler) {
                // Transactional chunks have no external side effects and can resume the last committed cursor.
                throw failure;
            }
            try {
                transactions.executeWithoutResult(status -> {
                    fence(execution, guard);
                    if (task.kind() == TransferKind.IMPORT) {
                        repository.review(execution, "Import interrupted; verify committed records");
                    } else {
                        repository.fail(execution, "Task processing failed");
                        releaseSource(task);
                    }
                });
                // Cleanup is safe only after the terminal state was committed under this execution's identity.
                if (uploadedId != null) {
                    deleteUnlinkedOutput(task, uploadedId);
                }
            } catch (RuntimeException stateFailure) {
                failure.addSuppressed(stateFailure);
                throw failure;
            }
            LogUtil.warn(TransferTaskService.class, "Transfer task {} failed", id, failure);
        } finally {
            if (output != null) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException cleanupFailure) {
                    LogUtil.warn(
                            TransferTaskService.class,
                            "Unable to remove temporary output for task {}",
                            id,
                            cleanupFailure);
                }
            }
        }
    }

    private TransferGateway.Execution fence(TransferGateway.Execution claimed, TaskLeaseGuard guard) {
        guard.lock();
        var locked = repository.lockExecution(claimed.id());
        if (locked.status() != TransferStatus.RUNNING
                || !claimed.id().equals(locked.id())
                || !java.util.Objects.equals(claimed.queueId(), locked.queueId())
                || claimed.generation() != locked.generation()
                || claimed.epoch() != locked.epoch()) {
            throw new CommonException(TransferResultCodeEnum.TASK_STATUS_CHANGED);
        }
        return locked;
    }

    private void report(TransferGateway.Execution execution, TaskLeaseGuard guard, long processed, long total) {
        if (processed < 0 || total < processed) {
            throw new CommonException(TransferResultCodeEnum.INVALID_TASK_PROGRESS);
        }
        transactions.executeWithoutResult(status -> {
            fence(execution, guard);
            repository.progress(execution, processed, total);
        });
    }

    private void protectSource(TransferTask task) {
        if (task.sourceFileId() == null) {
            return;
        }
        boolean alreadyLinked = files.references(task.sourceFileId(), task.ownerId(), false).stream()
                .anyMatch(
                        ref -> REF_TYPE.equals(ref.referenceType()) && task.id().equals(ref.referenceId()));
        if (!alreadyLinked) {
            files.attach(task.sourceFileId(), task.ownerId(), false, REF_TYPE, task.id());
        }
    }

    private void releaseSource(TransferTask task) {
        if (task.sourceFileId() != null) {
            files.detach(task.sourceFileId(), task.ownerId(), false, REF_TYPE, task.id());
        }
    }

    private void deleteUnlinkedOutput(TransferTask task, String fileId) {
        try {
            files.requestDeletion(fileId, task.ownerId(), false);
            files.cleanup(fileId);
        } catch (RuntimeException cleanupFailure) {
            LogUtil.warn(
                    TransferTaskService.class,
                    "Unable to remove orphan output {} for task {}",
                    fileId,
                    task.id(),
                    cleanupFailure);
        }
    }

    private TransferHandler handler(TransferKind kind, String key) {
        if (kind == null) {
            throw new CommonException(TransferResultCodeEnum.KIND_IS_REQUIRED);
        }
        TransferHandler handler = handlers.get(kind.name() + ":" + required(key, 64));
        if (handler == null) {
            throw new CommonException(TransferResultCodeEnum.UNKNOWN_TRANSFER_HANDLER);
        }
        return handler;
    }

    private static final class BoundedOutputStream extends FilterOutputStream {
        private final long limit;
        private long written;

        private BoundedOutputStream(OutputStream target, long limit) {
            super(target);
            this.limit = limit;
        }

        @Override
        public void write(int value) throws IOException {
            ensureRoom(1);
            out.write(value);
            written++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            ensureRoom(length);
            out.write(bytes, offset, length);
            written += length;
        }

        private void ensureRoom(int length) throws IOException {
            if (length < 0 || length > limit - written) {
                throw new IOException("export output exceeds limit");
            }
        }
    }
}
