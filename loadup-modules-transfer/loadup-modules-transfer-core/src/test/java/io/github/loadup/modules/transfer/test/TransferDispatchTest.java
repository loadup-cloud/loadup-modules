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
import static org.mockito.Mockito.anyString;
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
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Status;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.transfer.app.config.TransferTaskProperties;
import io.github.loadup.modules.transfer.app.converter.TransferDTOConverter;
import io.github.loadup.modules.transfer.app.service.TransferTaskService;
import io.github.loadup.modules.transfer.client.spi.TransferHandler;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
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
                null);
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
                mock(PlatformTransactionManager.class));
        service.retry("queued", "owner", false);
        verify(gateway).find("queued");
        verifyNoMoreInteractions(gateway);
        verifyNoInteractions(files);
        verify(converter).toDTO(queued);
    }

    @Test
    void deniedClaimsDoNotProcessAndFailuresDoNotAbortTheBatch() {
        var gateway = mock(TransferGateway.class);
        when(gateway.queued(20)).thenReturn(List.of("duplicate", "missing", "second"));
        when(gateway.find("duplicate")).thenReturn(Optional.of(task("duplicate")));
        when(gateway.find("missing")).thenReturn(Optional.empty());
        when(gateway.find("second")).thenReturn(Optional.of(task("second")));
        when(gateway.start(anyString())).thenReturn(false);
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemDefaultZone(),
                () -> "task-id",
                mock(PlatformTransactionManager.class));
        assertThat(service.executeQueuedTasks()).isFalse();
        verify(gateway).start("duplicate");
        verify(gateway).start("second");
        verify(gateway, never()).options(anyString());
    }

    @Test
    void emptyBatchSucceedsAndBatchSizeIsBounded() {
        var properties = new TransferTaskProperties();
        properties.setDispatchBatchSize(100);
        assertThat(properties.getDispatchBatchSize()).isEqualTo(100);
        assertThatThrownBy(() -> properties.setDispatchBatchSize(0)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> properties.setDispatchBatchSize(101)).isInstanceOf(CommonException.class);
        var gateway = mock(TransferGateway.class);
        when(gateway.queued(100)).thenReturn(List.of());
        var service = new TransferTaskService(
                gateway,
                mock(FileResourceFacade.class),
                List.of(),
                properties,
                mock(TransferDTOConverter.class),
                Clock.systemDefaultZone(),
                () -> "task-id",
                mock(PlatformTransactionManager.class));
        assertThat(service.executeQueuedTasks()).isTrue();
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
                uploads);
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
                null);
        when(gateway.waitingSources(20)).thenReturn(List.of("task"));
        when(gateway.find("task")).thenReturn(Optional.of(waiting));
        when(gateway.queued(20)).thenReturn(List.of());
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
                uploads);

        assertThat(service.executeQueuedTasks()).isTrue();
        verify(gateway).recordSourceCheck("task", "token", TransferStatus.WAITING_SOURCE);
        assertThat(service.executeQueuedTasks()).isTrue();
        verify(gateway).recordSourceCheck("task", "token", TransferStatus.SOURCE_FAILED);
        verify(gateway, never()).start(anyString());

        when(gateway.queued(20)).thenReturn(List.of("task"));
        assertThat(service.executeQueuedTasks()).isTrue();
        var order = inOrder(gateway);
        order.verify(gateway).recordSourceCheck("task", "token", TransferStatus.QUEUED);
        order.verify(gateway).start("task");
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
                LocalDateTime.now());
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
                uploads);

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
    void rollsBackTerminalUpdatesWhenSourceDetachFails() {
        var gateway = mock(TransferGateway.class);
        var files = mock(FileResourceFacade.class);
        var manager = mock(PlatformTransactionManager.class);
        var success = new SimpleTransactionStatus();
        var failure = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(success, failure);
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
                null);
        when(gateway.queued(20)).thenReturn(List.of("task"));
        when(gateway.find("task")).thenReturn(Optional.of(task));
        when(gateway.start("task")).thenReturn(true);
        when(gateway.options("task")).thenReturn(Map.of());
        when(gateway.fail("task", "Task processing failed")).thenReturn(true);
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
                manager);

        assertThat(service.executeQueuedTasks()).isFalse();

        var order = inOrder(gateway, files, manager);
        order.verify(manager).getTransaction(any());
        order.verify(gateway).succeed("task", null);
        order.verify(files).detach("source", "owner", false, "transfer-task", "task");
        order.verify(manager).rollback(success);
        order.verify(manager).getTransaction(any());
        order.verify(gateway).fail("task", "Task processing failed");
        order.verify(files).detach("source", "owner", false, "transfer-task", "task");
        order.verify(manager).rollback(failure);
        verify(manager, never()).commit(any());
    }
}
