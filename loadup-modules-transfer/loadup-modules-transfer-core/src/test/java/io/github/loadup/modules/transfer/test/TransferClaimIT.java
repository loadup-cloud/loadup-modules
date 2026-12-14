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

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;

@SpringBootTest(classes = TransferClaimIT.Application.class)
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class TransferClaimIT {
    private final TransferGateway gateway;

    @Autowired
    TransferClaimIT(TransferGateway gateway) {
        this.gateway = gateway;
    }

    @Test
    void concurrentWorkersClaimOnceAndRunningTasksAreNotSelectedAgain() throws Exception {
        String id = UUID.randomUUID().toString();
        gateway.insert(
                new TransferTask(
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
                        null),
                Map.of("importId", "reconciliation-1"));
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
                new TransferTask(
                        id,
                        "owner",
                        TransferKind.IMPORT,
                        "test",
                        "old",
                        null,
                        TransferStatus.WAITING_SOURCE,
                        0,
                        0,
                        null,
                        LocalDateTime.now(),
                        null,
                        null,
                        0L,
                        null),
                Map.of("option", "retained"));

        gateway.recordSourceCheck(id, "old", TransferStatus.SOURCE_FAILED);
        assertThat(gateway.find(id).orElseThrow().finishedAt()).isNotNull();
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

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {
        @Bean
        IdGenerator idGenerator() {
            return () -> UUID.randomUUID().toString();
        }
    }
}
