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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskTemplate;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class TransferClaimCases {
    private final TransferGateway gateway;
    private final PlatformTransactionManager transactions;
    private final JdbcTemplate jdbc;

    TransferClaimCases(TransferGateway gateway, PlatformTransactionManager transactions, JdbcTemplate jdbc) {
        this.gateway = gateway;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    private static TransferTask task(String id, TransferKind kind, String source, TransferStatus status) {
        return new TransferTask(
                id, "owner", kind, "test", source, null, status, 0, 0, null, LocalDateTime.now(), null, null, 0L, null);
    }

    private TransferTaskService service(FileResourceFacade files, List<TransferHandler> handlers, TaskTemplate tasks) {
        return new TransferTaskService(
                gateway,
                files,
                handlers,
                new TransferTaskProperties(),
                mock(TransferDTOConverter.class),
                Clock.systemUTC(),
                () -> UUID.randomUUID().toString(),
                transactions,
                null,
                tasks);
    }

    @Test
    void concurrentWorkersClaimOnceAndRunningTasksAreNotSelectedAgain() throws Exception {
        String id = UUID.randomUUID().toString();
        gateway.insert(
                task(id, TransferKind.EXPORT, null, TransferStatus.QUEUED), Map.of("importId", "reconciliation-1"));
        assertThat(gateway.options(id)).containsExactlyEntriesOf(Map.of("importId", "reconciliation-1"));
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.QUEUED);
        gateway.bind(id, 1, "queue");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Boolean> claim = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Claim barrier timed out");
                }
                try {
                    gateway.start(gateway.lockExecution(id));
                    return true;
                } catch (CommonException changed) {
                    return false;
                }
            };
            var first = executor.submit(claim);
            var second = executor.submit(claim);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            start.countDown();
        }
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.RUNNING);
        assertThatThrownBy(() -> gateway.start(gateway.lockExecution(id))).isInstanceOf(CommonException.class);
        var running = gateway.lockExecution(id);
        gateway.fail(running, "Synthetic failure");
        assertThat(gateway.requeue(id)).isTrue();
        gateway.bind(id, 2, "queue-2");
        var claimed = gateway.start(gateway.lockExecution(id));
        assertThat(claimed.queueId()).isEqualTo("queue-2");
        assertThat(claimed.generation()).isEqualTo(2);
        assertThatThrownBy(() -> gateway.progress(running, 1, 1)).isInstanceOf(CommonException.class);
        gateway.succeed(claimed, null);
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.SUCCEEDED);
        assertThatThrownBy(() -> gateway.start(gateway.lockExecution(id))).isInstanceOf(CommonException.class);
    }

    @Test
    void oldArchiveCheckCannotChangeTheReplacementSource() {
        String id = UUID.randomUUID().toString();
        gateway.insert(
                task(id, TransferKind.IMPORT, "old", TransferStatus.WAITING_SOURCE), Map.of("option", "retained"));

        gateway.recordSourceCheck(id, "old", TransferStatus.SOURCE_FAILED);
        var failed = gateway.find(id).orElseThrow();
        assertThat(failed.status()).isEqualTo(TransferStatus.SOURCE_FAILED);
        assertThat(failed.errorMessage()).isNotBlank();
        assertThat(failed.finishedAt()).isNotNull();
        assertThatThrownBy(() -> gateway.start(gateway.lockExecution(id))).isInstanceOf(CommonException.class);
        assertThat(gateway.replaceFailedSource(id, "old", "new", TransferStatus.WAITING_SOURCE))
                .isTrue();
        gateway.recordSourceCheck(id, "old", TransferStatus.SOURCE_FAILED);
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.WAITING_SOURCE);
        assertThat(gateway.find(id).orElseThrow().errorMessage()).isNull();
        gateway.recordSourceCheck(id, "new", TransferStatus.QUEUED);
        gateway.bind(id, 1, "queue");
        var first = gateway.start(gateway.lockExecution(id));
        var taker = gateway.resumeChunk(first);
        assertThat(taker.queueId()).isEqualTo(first.queueId());
        assertThat(taker.generation()).isEqualTo(first.generation());
        assertThat(taker.epoch()).isEqualTo(first.epoch() + 1);
        assertThatThrownBy(() -> gateway.progress(first, 1, 1)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.checkpoint(first, "cursor")).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.fail(first, "stale")).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.succeed(first, null)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.review(first, "stale")).isInstanceOf(CommonException.class);
        gateway.succeed(taker, null);
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.SUCCEEDED);
        assertThat(gateway.options(id)).containsEntry("option", "retained");
    }

    @Test
    void registrationRollsBackTaskAndOptionsTogether() {
        String id = UUID.randomUUID().toString();
        var template = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> template.executeWithoutResult(status -> {
                    gateway.insert(task(id, TransferKind.EXPORT, null, TransferStatus.QUEUED), Map.of("k", "v"));
                    throw new IllegalStateException("abort registration");
                }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(gateway.find(id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transfer_task_option WHERE task_id = ?", Long.class, id))
                .isZero();

        gateway.insert(task(id, TransferKind.EXPORT, null, TransferStatus.QUEUED), Map.of("k", "v"));
        assertThat(gateway.find(id)).isPresent();
        assertThat(gateway.options(id)).containsExactlyEntriesOf(Map.of("k", "v"));
    }

    @Test
    void crashAfterClaimMovesWholeFileImportToReview() throws Exception {
        String id = UUID.randomUUID().toString();
        gateway.insert(task(id, TransferKind.IMPORT, "source-1", TransferStatus.QUEUED), Map.of());
        gateway.bind(id, 1, "queue-1");
        var claimed = gateway.start(gateway.lockExecution(id));
        assertThat(claimed.status()).isEqualTo(TransferStatus.RUNNING);

        var handler = mock(TransferHandler.class);
        when(handler.kind()).thenReturn(io.github.loadup.modules.transfer.client.enums.TransferKind.IMPORT);
        when(handler.key()).thenReturn("test");
        var files = mock(FileResourceFacade.class);
        var service = service(files, List.of(handler), mock(TaskTemplate.class));
        var event = mock(TaskExecution.class);
        when(event.id()).thenReturn("queue-1");
        when(event.payload()).thenReturn(id);

        service.execute(event, () -> {});

        var stored = gateway.find(id).orElseThrow();
        assertThat(stored.status()).isEqualTo(TransferStatus.REVIEW_REQUIRED);
        assertThat(stored.errorMessage()).isEqualTo("Previous worker interrupted during file processing");
        assertThatThrownBy(() -> gateway.progress(claimed, 1, 1)).isInstanceOf(CommonException.class);
        verifyNoInteractions(files);
    }

    @Test
    void checkpointedChunkSurvivesLostAckWithoutReplayingWrite() throws Exception {
        String id = UUID.randomUUID().toString();
        gateway.insert(task(id, TransferKind.IMPORT, "source-1", TransferStatus.QUEUED), Map.of());
        gateway.bind(id, 1, "queue-1");

        var handler = new ChunkRecordingHandler();
        var files = mock(FileResourceFacade.class);
        when(files.download("source-1", "owner", false))
                .thenAnswer(invocation -> new FileDownload("source-1", InputStream.nullInputStream(), 0));
        var queue = mock(TaskTemplate.class);
        when(queue.submit(any())).thenReturn("queue-2");
        var service = service(files, List.of(handler), queue);
        var firstEvent = mock(TaskExecution.class);
        when(firstEvent.id()).thenReturn("queue-1");
        when(firstEvent.payload()).thenReturn(id);

        service.execute(firstEvent, () -> {});

        assertThat(handler.writes.get()).isEqualTo(1);
        assertThat(handler.cursors).hasSize(1);
        assertThat(handler.cursors.getFirst()).isNull();
        var queued = gateway.find(id).orElseThrow();
        assertThat(queued.status()).isEqualTo(TransferStatus.QUEUED);
        assertThat(queued.executionGeneration()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT checkpoint FROM transfer_task WHERE id = ?", String.class, id))
                .isEqualTo("cursor-2");

        service.execute(firstEvent, () -> {});
        assertThat(handler.writes.get()).isEqualTo(1);

        var nextEvent = mock(TaskExecution.class);
        when(nextEvent.id()).thenReturn("queue-2");
        when(nextEvent.payload()).thenReturn(id);
        service.execute(nextEvent, () -> {});

        assertThat(handler.writes.get()).isEqualTo(2);
        assertThat(handler.cursors).hasSize(2);
        assertThat(handler.cursors.get(1)).isEqualTo("cursor-2");
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.SUCCEEDED);
        verify(files).detach("source-1", "owner", false, "transfer-task", id);
    }

    @Test
    void reconcileMovesExhaustedQueueToReviewAndRejectsUnauthorizedResolve() {
        String id = UUID.randomUUID().toString();
        gateway.insert(task(id, TransferKind.IMPORT, null, TransferStatus.QUEUED), Map.of());
        gateway.bind(id, 1, "missing-queue");
        jdbc.update(
                "UPDATE transfer_task SET updated_at = ? WHERE id = ?",
                LocalDateTime.now(Clock.systemUTC()).minusMinutes(10),
                id);
        var queue = mock(TaskTemplate.class);
        when(queue.find("missing-queue")).thenReturn(Optional.empty());
        var service = service(mock(FileResourceFacade.class), List.of(), queue);

        service.reconcile();

        var review = gateway.find(id).orElseThrow();
        assertThat(review.status()).isEqualTo(TransferStatus.REVIEW_REQUIRED);
        assertThat(review.errorMessage()).isEqualTo("Queue unavailable or exhausted");
        long generation = review.executionGeneration();
        assertThatThrownBy(() -> service.resolve(id, generation, "owner", false, "ref", false))
                .isInstanceOf(CommonException.class);
        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.REVIEW_REQUIRED);

        service.resolve(id, generation, "admin", true, "ref", false);

        assertThat(gateway.find(id).orElseThrow().status()).isEqualTo(TransferStatus.FAILED);
        assertThat(jdbc.queryForObject(
                        "SELECT conclusion FROM transfer_review WHERE task_id = ? AND generation = ?",
                        String.class,
                        id,
                        generation))
                .isEqualTo("FAILED");
    }

    static final class ChunkRecordingHandler implements ChunkedImportHandler {
        final AtomicInteger writes = new AtomicInteger();
        final List<String> cursors = new ArrayList<>();

        @Override
        public String key() {
            return "test";
        }

        @Override
        public io.github.loadup.modules.transfer.client.enums.TransferKind kind() {
            return io.github.loadup.modules.transfer.client.enums.TransferKind.IMPORT;
        }

        @Override
        public String outputFilename() {
            return "output";
        }

        @Override
        public String outputContentType() {
            return "text/plain";
        }

        @Override
        public Chunk prepare(TransferContext context, InputStream input, String checkpoint) {
            cursors.add(checkpoint);
            if (checkpoint == null) {
                return new Chunk("cursor-2", writes::incrementAndGet);
            }
            return new Chunk(null, writes::incrementAndGet);
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {
        @Bean
        IdGenerator idGenerator() {
            return () -> UUID.randomUUID().toString();
        }
    }
}
