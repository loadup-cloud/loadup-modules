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
package io.github.loadup.modules.file.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.components.dfs.DfsStorageException;
import io.github.loadup.modules.file.app.port.FileUploadPort;
import io.github.loadup.modules.file.app.port.FileUploadPort.Status;
import io.github.loadup.modules.file.app.port.FileUploadPort.Upload;
import io.github.loadup.modules.file.app.service.FileUploadMaintenance;
import io.github.loadup.modules.file.app.service.FileUploadService;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class FileUploadServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);
    private static final long PART_SIZE = 16L * 1024 * 1024;
    private final FileUploadPort uploads = mock(FileUploadPort.class);
    private final DfsDirectUpload storage = mock(DfsDirectUpload.class);
    private final FileUploadService service = new FileUploadService(uploads, storage, CLOCK, manager());

    @Test
    void completesOutsideRowLockAndRejectsSupersededClaim() {
        var open = upload("token", Status.OPEN, NOW.plusHours(1), null, null);
        when(uploads.lock("token")).thenReturn(Optional.of(open));
        when(uploads.claimCompletion(eq("token"), anyString(), eq(NOW), eq(NOW.plusMinutes(5))))
                .thenReturn(true);
        when(storage.complete("token", "mpu", PART_SIZE + 3, PART_SIZE)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                    .isFalse();
            return true;
        });
        when(uploads.lockClaim(eq("token"), anyString())).thenReturn(Optional.empty(), Optional.of(open));
        assertThatThrownBy(() -> service.complete("owner", "token")).isInstanceOf(CommonException.class);
        verify(uploads, never()).ready(any(), any());
        service.complete("owner", "token");
        verify(uploads).ready("token", NOW);
    }

    @Test
    void grantsOnlyTheOwnersDeclaredPart() {
        var upload = upload("token", Status.OPEN, NOW.plusHours(1), null, null);
        when(uploads.lock("token")).thenReturn(Optional.of(upload));
        var grant = new DfsDirectUpload.UploadGrant(
                URI.create("https://s3.example.test/temp/token"),
                Map.of(),
                CLOCK.instant().plusSeconds(600));
        when(storage.signPart("token", "mpu", 2, 3, Duration.ofMinutes(10))).thenReturn(grant);

        assertThat(service.sign("owner", "token", 2).url()).isEqualTo(grant.url());
        assertThatThrownBy(() -> service.sign("other", "token", 2)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> service.sign("owner", "token", 3)).isInstanceOf(CommonException.class);
    }

    @Test
    void businessSubmissionQueuesArchiveWithoutCallingStorage() {
        when(uploads.lock("token"))
                .thenReturn(Optional.of(upload("token", Status.READY, NOW.plusHours(1), null, null)));
        service.archive("owner", "token", "form-instance", "f1");

        verify(uploads).queue("token", "form-instance", "f1", NOW);
        verifyNoInteractions(storage);
    }

    @Test
    void standaloneConfirmationQueuesOnceAndRejectsBusinessUploads() {
        var ready = upload("token", Status.READY, NOW.plusHours(1), null, null);
        var queued = upload("token", Status.QUEUED, NOW.plusHours(1), null, null);
        when(uploads.lock("token")).thenReturn(Optional.of(ready), Optional.of(queued));
        when(uploads.lock("attachment"))
                .thenReturn(Optional.of(upload("attachment", Status.QUEUED, NOW.plusHours(1), "form-instance", "f1")));

        service.archiveResource("owner", "token");
        service.archiveResource("owner", "token");
        assertThatThrownBy(() -> service.archiveResource("other", "token")).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> service.archiveResource("owner", "attachment")).isInstanceOf(CommonException.class);

        verify(uploads).queue("token", null, null, NOW);
        verifyNoInteractions(storage);
    }

    @Test
    void workerPublishesQueuedReferenceAndClearsOnlyExpiredUnusedTemp() {
        var files = mock(FileResourceGateway.class);
        var worker = worker(files);
        var queued = upload("queued", Status.QUEUED, NOW.minusDays(1), "form-instance", "f1");
        var unused = upload("unused", Status.OPEN, NOW.minusDays(2), null, null);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("queued"));
        when(uploads.expired(CLOCK.instant().minus(Duration.ofHours(1)), NOW, 32))
                .thenReturn(List.of("unused"));
        claim(queued, true);
        claim(unused, true);
        when(storage.archive("queued", "form-instance", "f1", PART_SIZE + 3)).thenAnswer(ignored -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                    .isFalse();
            return "resources/form-instance/f1/queued";
        });
        doAnswer(ignored -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                            .isFalse();
                    return null;
                })
                .when(storage)
                .discard("unused", "mpu");
        doAnswer(ignored -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                            .isTrue();
                    return null;
                })
                .when(files)
                .insert(any());

        worker.execute();

        verify(files)
                .insert(new FileResource(
                        "queued",
                        "owner",
                        "resources/form-instance/f1/queued",
                        "test.bin",
                        "application/octet-stream",
                        PART_SIZE + 3,
                        "s3",
                        "ACTIVE",
                        NOW,
                        NOW));
        verify(files).addReference(new FileReference("ref-id", "queued", "form-instance", "f1", NOW));
        verify(uploads).finishArchive("queued", Status.ARCHIVED, NOW);
        verify(storage).discard("unused", "mpu");
        verify(uploads).cleaned(unused, NOW);
    }

    @Test
    void workerPublishesStandaloneResourceWithoutCreatingAReference() {
        var files = mock(FileResourceGateway.class);
        var worker = worker(files);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("token"));
        claim(upload("token", Status.QUEUED, NOW.plusHours(1), null, null), true);
        when(storage.archive("token", "file-resource", "standalone", PART_SIZE + 3))
                .thenReturn("resources/file-resource/standalone/token");

        worker.execute();

        verify(files)
                .insert(new FileResource(
                        "token",
                        "owner",
                        "resources/file-resource/standalone/token",
                        "test.bin",
                        "application/octet-stream",
                        PART_SIZE + 3,
                        "s3",
                        "ACTIVE",
                        NOW,
                        NOW));
        verify(files, never()).addReference(any());
        verify(uploads).finishArchive("token", Status.ARCHIVED, NOW);
    }

    @Test
    void invalidArchiveSourceStopsRetryWhileTransientStorageFailureBacksOff() {
        var files = mock(FileResourceGateway.class);
        var worker = worker(files);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("missing", "transient"));
        for (String token : List.of("missing", "transient")) {
            claim(
                    upload(token, Status.QUEUED, NOW.plusHours(1), "transfer-task", "transfer-id"),
                    "missing".equals(token));
        }
        when(storage.archive("missing", "transfer-task", "transfer-id", PART_SIZE + 3))
                .thenThrow(new DfsStorageException(DfsStorageException.Code.ARCHIVE_SOURCE_INVALID));
        when(storage.archive("transient", "transfer-task", "transfer-id", PART_SIZE + 3))
                .thenThrow(new DfsStorageException(DfsStorageException.Code.OPERATION_FAILED));

        worker.execute();

        verify(uploads).finishArchive("missing", Status.ARCHIVE_FAILED, NOW);
        verify(uploads).retryLater(eq("transient"), anyString(), eq(NOW.plusMinutes(5)), eq(NOW));
        verifyNoInteractions(files);
        when(uploads.lock("missing"))
                .thenReturn(Optional.of(
                        upload("missing", Status.ARCHIVE_FAILED, NOW.minusHours(1), "transfer-task", "transfer-id")));
        assertThat(service.status("owner", "missing").state()).isEqualTo("ARCHIVE_FAILED");
        assertThatThrownBy(() -> service.archive("owner", "missing", "transfer-task", "transfer-id"))
                .isInstanceOf(CommonException.class);
    }

    @Test
    void expiredClaimCannotPublishAfterAnotherWorkerTakesOver() {
        var files = mock(FileResourceGateway.class);
        var worker = worker(files);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("superseded", "busy"));
        claim(upload("superseded", Status.QUEUED, NOW.plusHours(1), null, null), false);
        when(storage.archive("superseded", "file-resource", "standalone", PART_SIZE + 3))
                .thenReturn("resources/file-resource/standalone/superseded");

        worker.execute();

        verify(storage).archive("superseded", "file-resource", "standalone", PART_SIZE + 3);
        verify(storage, never()).archive(eq("busy"), anyString(), anyString(), eq(PART_SIZE + 3));
        verify(uploads, never()).finishArchive(anyString(), any(), any());
        verifyNoInteractions(files);
    }

    private void claim(Upload upload, boolean canFinish) {
        boolean publishing = upload.status() == Status.QUEUED;
        when(uploads.claimMaintenance(eq(upload.id()), eq(publishing), any(), anyString(), eq(NOW), any()))
                .thenAnswer(ignored -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                            .isTrue();
                    return Optional.of(upload);
                });
        if (canFinish) {
            when(uploads.lockClaim(eq(upload.id()), anyString())).thenAnswer(ignored -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                        .isTrue();
                return Optional.of(upload);
            });
        }
    }

    private FileUploadMaintenance worker(FileResourceGateway files) {
        return new FileUploadMaintenance(uploads, files, storage, CLOCK, () -> "ref-id", manager());
    }

    private PlatformTransactionManager manager() {
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(ignored -> {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            return new SimpleTransactionStatus();
        });
        doAnswer(ignored -> {
                    TransactionSynchronizationManager.setActualTransactionActive(false);
                    return null;
                })
                .when(transactions)
                .commit(any());
        doAnswer(ignored -> {
                    TransactionSynchronizationManager.setActualTransactionActive(false);
                    return null;
                })
                .when(transactions)
                .rollback(any());
        return transactions;
    }

    private static Upload upload(String id, Status status, LocalDateTime expiration, String type, String referenceId) {
        return new Upload(
                id,
                "owner",
                "test.bin",
                "application/octet-stream",
                PART_SIZE + 3,
                "mpu",
                expiration.toInstant(ZoneOffset.UTC),
                status,
                type,
                referenceId,
                false);
    }
}
