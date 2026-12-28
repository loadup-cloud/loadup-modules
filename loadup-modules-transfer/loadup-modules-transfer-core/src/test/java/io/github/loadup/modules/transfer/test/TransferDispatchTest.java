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
package io.github.loadup.modules.transfer.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskSubmission;
import io.github.loadup.components.task.TaskTemplate;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Status;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.dto.FileResourceDTO;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.transfer.app.config.TransferTaskProperties;
import io.github.loadup.modules.transfer.app.converter.TransferDTOConverter;
import io.github.loadup.modules.transfer.app.service.TransferTaskService;
import io.github.loadup.modules.transfer.client.spi.ChunkedImportHandler;
import io.github.loadup.modules.transfer.client.spi.TransferContext;
import io.github.loadup.modules.transfer.client.spi.TransferHandler;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class TransferDispatchTest {
    private static final io.github.loadup.modules.transfer.client.enums.TransferKind IMPORT =
            io.github.loadup.modules.transfer.client.enums.TransferKind.IMPORT;

    private static TransferTask task(String id) {
        return new TransferTask(
                id,
                "owner",
                TransferKind.EXPORT,
                "test",
                null,
                null,
                TransferStatus.QUEUED,
                0,
                0,
                null,
                LocalDateTime.now(),
                null,
                null,
                0L,
                null);
    }

    private static TransferTask runningImport(long generation) {
        return new TransferTask(
                "task",
                "owner",
                TransferKind.IMPORT,
                "test",
                "source",
                null,
                TransferStatus.RUNNING,
                0,
                0,
                null,
                LocalDateTime.now(),
                null,
                null,
                generation,
                null);
    }

    private static TransferGateway.Execution execution(
            long generation, long epoch, TransferStatus status, String checkpoint) {
        return new TransferGateway.Execution("task", "queue", generation, epoch, status, checkpoint);
    }

    @Test
    void queuedRetryDoesNotReattachFilesOrDispatchAgain() {
        var gateway = mock(TransferGateway.class);
        var queued = task("queued");
        when(gateway.find("queued")).thenReturn(Optional.of(queued));
        var files = mock(FileResourceFacade.class);
        var converter = mock(TransferDTOConverter.class);
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(),
                new TransferTaskProperties(),
                converter,
                Clock.systemDefaultZone(),
                () -> "task-id",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        service.retry("queued", "owner", false);
        verify(gateway).find("queued");
        verifyNoMoreInteractions(gateway);
        verifyNoInteractions(files);
        verify(converter).toDTO(queued);
    }

    @Test
    void staleDeliveryCannotStartNewGeneration() throws Exception {
        var gateway = mock(TransferGateway.class);
        when(gateway.lockExecution("task")).thenReturn(execution(2, 0, TransferStatus.QUEUED, null));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("old");
        when(event.payload()).thenReturn("task");
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "id",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        service.execute(event, () -> {});
        verify(gateway, never()).start(any());
        assertThatThrownBy(() -> service.execute(event, () -> {
                    throw new IllegalStateException("lost");
                }))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void interruptedWholeFileIsNeverReplayedAndOnlyAdminMayResolveIt() throws Exception {
        var gateway = mock(TransferGateway.class);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "id",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");
        when(gateway.lockExecution("task")).thenReturn(execution(1, 0, TransferStatus.RUNNING, null));
        var running = mock(TransferTask.class);
        when(running.status()).thenReturn(TransferStatus.RUNNING);
        when(running.kind()).thenReturn(TransferKind.EXPORT);
        when(gateway.find("task")).thenReturn(Optional.of(running));
        service.execute(event, () -> {});
        verify(gateway)
                .review(any(TransferGateway.Execution.class), eq("Previous worker interrupted during file processing"));
        verify(gateway, never()).start(any());
        assertThatThrownBy(() -> service.resolve("task", 1, "owner", false, "reference", false))
                .isInstanceOf(CommonException.class);
    }

    @Test
    void emptyBatchSucceedsAndBatchSizeIsBounded() {
        var properties = new TransferTaskProperties();
        properties.setDispatchBatchSize(100);
        assertThat(properties.getDispatchBatchSize()).isEqualTo(100);
        assertThatThrownBy(() -> properties.setDispatchBatchSize(0)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> properties.setDispatchBatchSize(101)).isInstanceOf(CommonException.class);
        var gateway = mock(TransferGateway.class);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                properties,
                mock(TransferDTOConverter.class),
                Clock.systemDefaultZone(),
                () -> "task-id",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        service.reconcile();
    }

    @Test
    void reconcileTreatsMissingQueueAsLostWithoutLookupAndContinuesCandidates() {
        var gateway = mock(TransferGateway.class);
        var queue = mock(TaskTemplate.class);
        var properties = new TransferTaskProperties();
        var missing = new TransferGateway.Execution("missing", null, 1, 0, TransferStatus.QUEUED, null);
        var next = new TransferGateway.Execution("next", "queue", 1, 0, TransferStatus.QUEUED, null);
        when(gateway.stalled(any(), eq(properties.getDispatchBatchSize()))).thenReturn(List.of(missing, next));
        when(gateway.lockExecution("missing")).thenReturn(missing);
        when(queue.find("queue")).thenReturn(Optional.empty());
        when(gateway.lockExecution("next")).thenReturn(next);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                properties,
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "id",
                mock(PlatformTransactionManager.class),
                null,
                queue);

        service.reconcile();

        verify(queue, never()).find((String) null);
        verify(queue).find("queue");
        verify(gateway).review(missing, "Queue unavailable or exhausted");
        verify(gateway).review(next, "Queue unavailable or exhausted");
    }

    @Test
    void reconcileSkipsReviewWhenTheCandidateEpochChanged() {
        var gateway = mock(TransferGateway.class);
        var queue = mock(TaskTemplate.class);
        var properties = new TransferTaskProperties();
        var candidate = new TransferGateway.Execution("task", "queue", 1, 0, TransferStatus.QUEUED, null);
        var advanced = new TransferGateway.Execution("task", "queue", 1, 1, TransferStatus.QUEUED, null);
        when(gateway.stalled(any(), eq(properties.getDispatchBatchSize()))).thenReturn(List.of(candidate));
        when(queue.find("queue")).thenReturn(Optional.empty());
        when(gateway.lockExecution("task")).thenReturn(advanced);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                properties,
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "id",
                mock(PlatformTransactionManager.class),
                null,
                queue);

        service.reconcile();

        verify(gateway, never()).review(any(), any());
    }

    @Test
    void directImportRecordsTheFileAndWaitsForItsArchive() {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var uploads = mock(FileUploadFacade.class);
        var handler = mock(TransferHandler.class);
        when(handler.kind()).thenReturn(IMPORT);
        when(handler.key()).thenReturn("test");
        var converter = mock(TransferDTOConverter.class);
        var properties = new TransferTaskProperties();
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                properties,
                converter,
                Clock.systemUTC(),
                () -> "task-id",
                mock(PlatformTransactionManager.class),
                uploads,
                mock(TaskTemplate.class));
        when(uploads.status("owner", "token"))
                .thenReturn(new Status("READY", Instant.MAX, properties.getMaxInputBytes() + 1))
                .thenReturn(new Status("READY", Instant.MAX, 1024));

        assertThatThrownBy(() -> service.submit("owner", IMPORT, "test", "existing", "token", Map.of()))
                .isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> service.submit("owner", IMPORT, "test", null, "token", Map.of()))
                .isInstanceOf(CommonException.class);
        verify(gateway, never()).insert(any(), any());
        verify(uploads, never()).archive(any(), any(), any(), any());

        service.submit("owner", IMPORT, "test", null, "token", Map.of());

        var task = ArgumentCaptor.forClass(TransferTask.class);
        var order = inOrder(uploads, gateway);
        order.verify(uploads).archive("owner", "token", "transfer-task", "task-id");
        order.verify(gateway).insert(task.capture(), eq(Map.of()));
        assertThat(task.getValue().status()).isEqualTo(TransferStatus.WAITING_SOURCE);
        assertThat(task.getValue().sourceFileId()).isEqualTo("token");
        verifyNoInteractions(files);
    }

    @Test
    void dispatchPromotesOnlyArchivedSources() {
        var gateway = mock(TransferGateway.class);
        var uploads = mock(FileUploadFacade.class);
        var queue = mock(TaskTemplate.class);
        when(queue.submit(any())).thenReturn("queue");
        when(gateway.recordSourceCheck("task", "token", TransferStatus.QUEUED)).thenReturn(true);
        var waiting = new TransferTask(
                "task",
                "owner",
                TransferKind.IMPORT,
                "test",
                "token",
                null,
                TransferStatus.WAITING_SOURCE,
                0,
                0,
                null,
                LocalDateTime.now(),
                null,
                null,
                0L,
                null);
        when(gateway.waitingSources(20)).thenReturn(List.of("task"));
        when(gateway.find("task")).thenReturn(Optional.of(waiting));
        when(uploads.status("owner", "token"))
                .thenReturn(new Status("QUEUED", Instant.MAX, 1024))
                .thenReturn(new Status("ARCHIVE_FAILED", Instant.MAX, 1024))
                .thenReturn(new Status("ARCHIVED", Instant.MAX, 1024));
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task-id",
                mock(PlatformTransactionManager.class),
                uploads,
                queue);

        service.reconcile();
        verify(gateway).recordSourceCheck("task", "token", TransferStatus.WAITING_SOURCE);
        service.reconcile();
        verify(gateway).recordSourceCheck("task", "token", TransferStatus.SOURCE_FAILED);
        verify(gateway, never()).start(any());

        service.reconcile();
        var order = inOrder(gateway);
        order.verify(gateway).recordSourceCheck("task", "token", TransferStatus.QUEUED);
        order.verify(gateway).bind("task", 1, "queue");
        verify(queue).submit(TaskSubmission.immediate("transfer.execute", "task:1", "task"));
        verify(gateway, never()).start(any());
    }

    @Test
    void retryUsesStoredIdForQueuePayloadAndBinding() {
        verifyRetryIdentity(TransferStatus.FAILED);
        verifyRetryIdentity(TransferStatus.SOURCE_FAILED);
    }

    private void verifyRetryIdentity(TransferStatus status) {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var queue = mock(TaskTemplate.class);
        boolean replace = status == TransferStatus.SOURCE_FAILED;
        var failed = new TransferTask(
                "task",
                "owner",
                replace ? TransferKind.IMPORT : TransferKind.EXPORT,
                "test",
                replace ? "old-token" : null,
                null,
                status,
                0,
                0,
                "failed",
                LocalDateTime.now(),
                null,
                LocalDateTime.now(),
                2L,
                null);
        when(gateway.find("task")).thenReturn(Optional.of(failed));
        if (replace) {
            when(files.get("source", "owner", false)).thenReturn(mock(FileResourceDTO.class));
            when(gateway.replaceFailedSource("task", "old-token", "source", TransferStatus.QUEUED))
                    .thenReturn(true);
        } else {
            when(gateway.requeue("task")).thenReturn(true);
        }
        when(queue.submit(any(TaskSubmission.class))).thenReturn("queue");
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "unused",
                mock(PlatformTransactionManager.class),
                null,
                queue);

        service.retry(" task ", "owner", false, replace ? "source" : null, null);

        verify(queue).submit(TaskSubmission.immediate("transfer.execute", "task:3", "task"));
        verify(gateway).bind("task", 3, "queue");
    }

    @Test
    void replacingFailedSourceBindsNewUploadToTheSameTask() {
        var gateway = mock(TransferGateway.class);
        var uploads = mock(FileUploadFacade.class);
        var converter = mock(TransferDTOConverter.class);
        var failed = new TransferTask(
                "task",
                "owner",
                TransferKind.IMPORT,
                "test",
                "old-token",
                null,
                TransferStatus.SOURCE_FAILED,
                0,
                0,
                "Source file could not be archived",
                LocalDateTime.now(),
                null,
                LocalDateTime.now(),
                0L,
                null);
        when(gateway.find("task")).thenReturn(Optional.of(failed));
        when(uploads.status("owner", "new-token")).thenReturn(new Status("READY", Instant.MAX, 1024));
        when(gateway.replaceFailedSource("task", "old-token", "new-token", TransferStatus.WAITING_SOURCE))
                .thenReturn(true);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                new TransferTaskProperties(),
                converter,
                Clock.systemUTC(),
                () -> "unused",
                mock(PlatformTransactionManager.class),
                uploads,
                mock(TaskTemplate.class));

        assertThatThrownBy(() -> service.retry("task", "other", false, null, "new-token"))
                .isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> service.retry("task", "owner", false)).isInstanceOf(CommonException.class);
        service.retry("task", "owner", false, null, "new-token");

        var order = inOrder(uploads, gateway);
        order.verify(uploads).archive("owner", "new-token", "transfer-task", "task");
        order.verify(gateway).replaceFailedSource("task", "old-token", "new-token", TransferStatus.WAITING_SOURCE);
        var replacement = ArgumentCaptor.forClass(TransferTask.class);
        verify(converter).toDTO(replacement.capture());
        assertThat(replacement.getValue().handlerKey()).isEqualTo("test");
        assertThat(replacement.getValue().id()).isEqualTo("task");
        assertThat(replacement.getValue().sourceFileId()).isEqualTo("new-token");
        assertThat(replacement.getValue().errorMessage()).isNull();
    }

    @Test
    void resumedChunkCommitsBeforeSchedulingTheNextGeneration() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var queue = mock(TaskTemplate.class);
        var handler = mock(ChunkedImportHandler.class);
        var write = mock(Runnable.class);
        when(handler.kind()).thenReturn(IMPORT);
        when(handler.key()).thenReturn("test");
        var task = runningImport(1);
        var initial = execution(1, 0, TransferStatus.RUNNING, "first");
        var claimed = execution(1, 1, TransferStatus.RUNNING, "first");
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.lockExecution("task")).thenReturn(initial, claimed);
        when(gateway.resumeChunk(any())).thenReturn(claimed);
        when(files.download("source", "owner", false))
                .thenReturn(new FileDownload("source", InputStream.nullInputStream(), 0));
        when(handler.prepare(any(), any(), eq("first"))).thenReturn(new ChunkedImportHandler.Chunk("second", write));
        when(queue.submit(any())).thenReturn("next");
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task",
                mock(PlatformTransactionManager.class),
                null,
                queue);
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");
        service.execute(event, () -> {});
        var order = inOrder(gateway, write, queue);
        order.verify(gateway).resumeChunk(initial);
        order.verify(write).run();
        order.verify(gateway).checkpoint(claimed, "second");
        order.verify(queue).submit(any());
        order.verify(gateway).bind("task", 2, "next");
        verify(gateway, never()).succeed(any(), any());
    }

    @Test
    void takeoverAfterExportUploadCannotPublishTheStagedFile() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var handler = mock(TransferHandler.class);
        when(handler.kind()).thenReturn(io.github.loadup.modules.transfer.client.enums.TransferKind.EXPORT);
        when(handler.key()).thenReturn("test");
        var queued = execution(1, 0, TransferStatus.QUEUED, null);
        var claimed = execution(1, 1, TransferStatus.RUNNING, null);
        var newer = execution(1, 2, TransferStatus.RUNNING, null);
        when(gateway.find("task")).thenReturn(Optional.of(task("task")));
        when(gateway.lockExecution("task")).thenReturn(queued, newer);
        when(gateway.start(queued)).thenReturn(claimed);
        when(gateway.options("task")).thenReturn(Map.of());
        when(files.stageOutput(eq("owner"), any(), any(), anyLong(), any())).thenReturn("staged");
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");

        assertThatThrownBy(() -> service.execute(event, () -> {})).isInstanceOf(CommonException.class);
        verify(files).stageOutput(eq("owner"), any(), any(), anyLong(), any());
        verify(files, never()).publishStaged(any(), any());
        verify(gateway, never()).succeed(any(), any());
    }

    @Test
    void epochChangeAfterTakeoverBlocksTheChunkWrite() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var handler = mock(ChunkedImportHandler.class);
        var write = mock(Runnable.class);
        when(handler.kind()).thenReturn(IMPORT);
        when(handler.key()).thenReturn("test");
        var task = runningImport(1);
        var initial = execution(1, 0, TransferStatus.RUNNING, "first");
        var claimed = execution(1, 1, TransferStatus.RUNNING, "first");
        var takenOver = execution(1, 2, TransferStatus.RUNNING, "first");
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.lockExecution("task")).thenReturn(initial, claimed, takenOver);
        when(gateway.resumeChunk(any())).thenReturn(claimed);
        when(files.download("source", "owner", false))
                .thenReturn(new FileDownload("source", InputStream.nullInputStream(), 0));
        when(handler.prepare(any(), any(), eq("first"))).thenReturn(new ChunkedImportHandler.Chunk("second", write));
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");

        assertThatThrownBy(() -> service.execute(event, () -> {})).isInstanceOf(CommonException.class);
        verify(write, never()).run();
        verify(gateway, never()).checkpoint(any(), any());
        verify(gateway, never()).succeed(any(), any());
        verify(gateway, never()).review(any(), any());
    }

    @Test
    void generationChangeBlocksTerminalSideEffects() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var handler = mock(TransferHandler.class);
        when(handler.kind()).thenReturn(IMPORT);
        when(handler.key()).thenReturn("test");
        var task = new TransferTask(
                "task",
                "owner",
                TransferKind.IMPORT,
                "test",
                "source",
                null,
                TransferStatus.QUEUED,
                0,
                0,
                null,
                LocalDateTime.now(),
                null,
                null,
                0L,
                null);
        var initial = execution(0, 0, TransferStatus.QUEUED, null);
        var claimed = execution(0, 1, TransferStatus.RUNNING, null);
        var nextGeneration = execution(1, 1, TransferStatus.RUNNING, null);
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.lockExecution("task")).thenReturn(initial, nextGeneration);
        when(gateway.start(any())).thenReturn(claimed);
        when(gateway.options("task")).thenReturn(Map.of());
        when(files.download("source", "owner", false))
                .thenReturn(new FileDownload("source", InputStream.nullInputStream(), 0));
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task-id",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");

        assertThatThrownBy(() -> service.execute(event, () -> {})).isInstanceOf(CommonException.class);
        verify(gateway, never()).succeed(any(), any());
        verify(gateway, never()).review(any(), any());
        verify(gateway, never()).fail(any(), any());
        verify(files, never()).detach(any(), any(), anyBoolean(), any(), any());
    }

    @Test
    void statusChangeRejectsProgressFromTheClaimedWorker() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var handler = mock(ChunkedImportHandler.class);
        var write = mock(Runnable.class);
        when(handler.kind()).thenReturn(IMPORT);
        when(handler.key()).thenReturn("test");
        var task = runningImport(1);
        var initial = execution(1, 0, TransferStatus.RUNNING, "first");
        var claimed = execution(1, 1, TransferStatus.RUNNING, "first");
        var checkpointed = execution(1, 1, TransferStatus.QUEUED, "second");
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.lockExecution("task")).thenReturn(initial, claimed, checkpointed);
        when(gateway.resumeChunk(any())).thenReturn(claimed);
        when(files.download("source", "owner", false))
                .thenReturn(new FileDownload("source", InputStream.nullInputStream(), 0));
        when(handler.prepare(any(), any(), eq("first"))).thenAnswer(invocation -> {
            ((TransferContext) invocation.getArgument(0)).report(1, 1);
            return new ChunkedImportHandler.Chunk("second", write);
        });
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task",
                mock(PlatformTransactionManager.class),
                null,
                mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue");
        when(event.payload()).thenReturn("task");

        assertThatThrownBy(() -> service.execute(event, () -> {})).isInstanceOf(CommonException.class);
        verify(gateway, never()).progress(any(), anyLong(), anyLong());
        verify(write, never()).run();
        verify(gateway, never()).checkpoint(any(), any());
        verify(gateway, never()).succeed(any(), any());
    }

    @Test
    void rollsBackTerminalUpdatesWhenSourceDetachFails() throws Exception {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var manager = mock(PlatformTransactionManager.class);
        var success = new SimpleTransactionStatus();
        var failure = new SimpleTransactionStatus();
        var claim = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(claim, success, failure);
        var handler = mock(TransferHandler.class);
        when(handler.kind()).thenReturn(io.github.loadup.modules.transfer.client.enums.TransferKind.IMPORT);
        when(handler.key()).thenReturn("test");
        var task = new TransferTask(
                "task",
                "owner",
                TransferKind.IMPORT,
                "test",
                "source",
                null,
                TransferStatus.QUEUED,
                0,
                0,
                null,
                LocalDateTime.now(),
                null,
                null,
                0L,
                null);
        var initial = execution(0, 0, TransferStatus.QUEUED, null);
        var claimed = execution(0, 1, TransferStatus.RUNNING, null);
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.lockExecution("task")).thenReturn(initial, claimed);
        when(gateway.start(any())).thenReturn(claimed);
        when(gateway.options("task")).thenReturn(Map.of());
        when(files.download("source", "owner", false))
                .thenReturn(new FileDownload("source", InputStream.nullInputStream(), 0));
        doThrow(new IllegalStateException("Detach failed"))
                .when(files)
                .detach("source", "owner", false, "transfer-task", "task");
        var service = new TransferTaskService(
                gateway,
                files,
                List.of(handler),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> "task-id",
                manager,
                null,
                mock(TaskTemplate.class));

        var event = mock(TaskExecution.class);
        when(event.payload()).thenReturn("task");
        when(event.id()).thenReturn("queue");
        service.execute(event, () -> {});
        verify(manager).rollback(success);
        verify(gateway)
                .review(any(TransferGateway.Execution.class), eq("Import interrupted; verify committed records"));
        verify(manager).commit(failure);
    }
}
