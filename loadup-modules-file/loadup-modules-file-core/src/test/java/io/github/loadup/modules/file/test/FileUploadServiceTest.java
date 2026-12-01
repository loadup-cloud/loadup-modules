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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.modules.file.app.service.FileUploadMaintenance;
import io.github.loadup.modules.file.app.service.FileUploadService;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Status;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Upload;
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

class FileUploadServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);
    private static final long PART_SIZE = 16L * 1024 * 1024;
    private final FileUploadStore uploads = mock(FileUploadStore.class);
    private final DfsDirectUpload storage = mock(DfsDirectUpload.class);
    private final FileUploadService service = new FileUploadService(uploads, storage, CLOCK);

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
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        var worker = new FileUploadMaintenance(uploads, files, storage, CLOCK, () -> "ref-id", transactions);
        var queued = upload("queued", Status.QUEUED, NOW.minusDays(1), "form-instance", "f1");
        var unused = upload("unused", Status.OPEN, NOW.minusDays(2), null, null);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("queued"));
        when(uploads.expired(CLOCK.instant().minus(Duration.ofHours(1)), NOW, 32))
                .thenReturn(List.of("unused"));
        when(uploads.lock("queued")).thenReturn(Optional.of(queued));
        when(uploads.lock("unused")).thenReturn(Optional.of(unused));
        when(storage.archive("queued", "form-instance", "f1", PART_SIZE + 3))
                .thenReturn("resources/form-instance/f1/queued");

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
        verify(uploads).archived("queued", NOW);
        verify(storage).discard("unused", "mpu");
        verify(uploads).cleaned(unused, NOW);
    }

    @Test
    void workerPublishesStandaloneResourceWithoutCreatingAReference() {
        var files = mock(FileResourceGateway.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        var worker = new FileUploadMaintenance(uploads, files, storage, CLOCK, () -> "ref-id", transactions);
        when(uploads.queued(NOW, 32)).thenReturn(List.of("token"));
        when(uploads.lock("token"))
                .thenReturn(Optional.of(upload("token", Status.QUEUED, NOW.plusHours(1), null, null)));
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
        verify(uploads).archived("token", NOW);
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
