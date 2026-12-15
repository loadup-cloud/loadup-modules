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
package io.github.loadup.modules.transfer.test;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.task.TaskSubmission;
import io.github.loadup.components.task.TaskTemplate;
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import io.github.loadup.modules.transfer.infrastructure.repository.TransferGatewayImpl;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
        classes = TransferProcessIT.Application.class,
        properties = {
            "loadup.database.schema=transfer_process_it",
            "spring.flyway.locations=classpath:db/migration/modules/postgresql/transfer,classpath:db/migration/framework/postgresql/task",
            "spring.flyway.placeholders.taskTablePrefix=loadup_",
            "loadup.task.worker-enabled=false"
        })
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class TransferProcessIT {
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactions;
    private final TaskTemplate tasks;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final String schema;
    private final Map<Process, Path> processes = new ConcurrentHashMap<>();
    private final List<Path> tempFiles = new ArrayList<>();

    @Autowired
    TransferProcessIT(
            DataSource dataSource, JdbcTemplate jdbc, PlatformTransactionManager transactions, TaskTemplate tasks) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.tasks = tasks;
        if (dataSource instanceof HikariDataSource hikari) {
            this.jdbcUrl = hikari.getJdbcUrl();
            this.username = hikari.getUsername();
            this.password = hikari.getPassword();
        } else {
            try (var connection = dataSource.getConnection()) {
                this.jdbcUrl = connection.getMetaData().getURL();
                this.username = connection.getMetaData().getUserName();
                this.password = "";
            } catch (Exception failure) {
                throw new IllegalStateException("Unable to inspect test datasource", failure);
            }
        }
        this.schema = jdbc.queryForObject("SELECT current_schema()", String.class);
    }

    @AfterEach
    void cleanup() {
        for (Process process : new ArrayList<>(processes.keySet())) {
            if (process.isAlive()) {
                process.destroyForcibly();
                try {
                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Transfer worker process did not terminate");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        for (Path log : processes.values()) {
            try {
                Files.deleteIfExists(log);
            } catch (IOException ignored) {
                // Best effort removal of temporary worker logs.
            }
        }
        processes.clear();
        for (Path temp : tempFiles) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // Best effort removal of test coordination files.
            }
        }
        tempFiles.clear();
    }

    @Test
    void forcedProcessExitResumesChunkAfterNaturalLeaseExpiryWithoutDuplicates() throws Exception {
        String taskId = UUID.randomUUID().toString().replace("-", "");
        Path work = Files.createTempDirectory("transfer-process-");
        Path signal = work.resolve("signal");
        Path release1 = work.resolve("release1");
        Path release2 = work.resolve("release2");
        tempFiles.addAll(List.of(signal, release1, release2, work));
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS transfer_process_marker (
                    task_id VARCHAR(64) NOT NULL,
                    chunk_no INT NOT NULL,
                    chunk_size INT NOT NULL,
                    chunk_digest VARCHAR(64) NOT NULL,
                    PRIMARY KEY (task_id, chunk_no)
                )
                """);
        seedTask(taskId, signal, release1, release2);

        Process first = startWorker(4_000, 100);
        await("first worker to commit first chunk and block second", Duration.ofSeconds(20), () -> {
            TransferRow task = transfer(taskId).orElse(null);
            TaskRow queue = queueTask(taskId + ":2").orElse(null);
            return task != null
                    && task.status().equals("RUNNING")
                    && task.generation() == 2
                    && task.epoch() == 2
                    && String.valueOf(TransferChunkProcessFixture.CHUNK_SIZE).equals(task.checkpoint())
                    && queue != null
                    && queue.status().equals("RUNNING")
                    && queue.attempts() == 1
                    && "release1".equals(readIfPresent(signal))
                    && markerCount(taskId) == 1;
        });
        TransferRow beforeKill = transfer(taskId).orElseThrow();
        TaskRow firstQueue = queueTask(taskId + ":2").orElseThrow();
        assertThat(firstQueue.claimToken()).isNotNull();
        assertThat(firstQueue.leaseUntil()).isNotNull();

        first.destroyForcibly();
        assertThat(first.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(first.isAlive()).isFalse();
        Path firstLog = processes.remove(first);
        if (firstLog != null) {
            Files.deleteIfExists(firstLog);
        }

        TransferRow afterDeath = transfer(taskId).orElseThrow();
        TaskRow queueAfterDeath = queueTask(taskId + ":2").orElseThrow();
        assertThat(afterDeath).isEqualTo(beforeKill);
        assertThat(queueAfterDeath.status()).isEqualTo("RUNNING");
        assertThat(queueAfterDeath.attempts()).isEqualTo(1);
        assertThat(queueAfterDeath.claimToken()).isEqualTo(firstQueue.claimToken());
        assertThat(markerCount(taskId)).isEqualTo(1);

        Files.writeString(release1, "go");
        Files.deleteIfExists(signal);
        Process second = startWorker(4_000, 100);
        await("second worker to reclaim expired lease and block second release", Duration.ofSeconds(25), () -> {
            TransferRow task = transfer(taskId).orElse(null);
            TaskRow queue = queueTask(taskId + ":2").orElse(null);
            return task != null
                    && task.status().equals("RUNNING")
                    && task.generation() == 2
                    && task.epoch() == 3
                    && task.queueTaskId().equals(firstQueue.id())
                    && String.valueOf(TransferChunkProcessFixture.CHUNK_SIZE).equals(task.checkpoint())
                    && queue != null
                    && queue.status().equals("RUNNING")
                    && queue.attempts() == 2
                    && queue.claimToken() != null
                    && !queue.claimToken().equals(firstQueue.claimToken())
                    && !queue.leaseUntil().isBefore(firstQueue.leaseUntil())
                    && "release2".equals(readIfPresent(signal))
                    && markerCount(taskId) == 1;
        });
        TaskRow secondQueue = queueTask(taskId + ":2").orElseThrow();
        assertThat(secondQueue.claimToken()).isNotEqualTo(firstQueue.claimToken());

        Files.writeString(release2, "go");
        await(
                "all chunks to complete after resume",
                Duration.ofSeconds(25),
                () -> transfer(taskId)
                        .map(task -> task.status().equals("SUCCEEDED"))
                        .orElse(false));

        TransferRow completed = transfer(taskId).orElseThrow();
        assertThat(completed.generation()).isGreaterThanOrEqualTo(2);
        assertThat(completed.finishedAt()).isNotNull();
        assertThat(markerCount(taskId)).isEqualTo(TransferChunkProcessFixture.CHUNK_COUNT);
        List<MarkerRow> markers = jdbc.query(
                """
                SELECT chunk_no, chunk_size, chunk_digest
                FROM transfer_process_marker WHERE task_id = ? ORDER BY chunk_no
                """,
                (rs, rowNum) ->
                        new MarkerRow(rs.getInt("chunk_no"), rs.getInt("chunk_size"), rs.getString("chunk_digest")),
                taskId);
        List<String> expectedDigests = TransferChunkProcessFixture.chunkDigests();
        assertThat(markers).hasSize(TransferChunkProcessFixture.CHUNK_COUNT);
        for (int index = 0; index < TransferChunkProcessFixture.CHUNK_COUNT; index++) {
            MarkerRow marker = markers.get(index);
            assertThat(marker.chunkNo()).isEqualTo(index + 1);
            assertThat(marker.chunkSize()).isEqualTo(TransferChunkProcessFixture.CHUNK_SIZE);
            assertThat(marker.chunkDigest()).isEqualTo(expectedDigests.get(index));
        }
        assertThat(queueTaskCount(taskId)).isZero();
        assertThat(processes.keySet()).containsExactly(second);
    }

    private void seedTask(String taskId, Path signal, Path release1, Path release2) {
        TransferGateway gateway =
                new TransferGatewayImpl(jdbc, () -> UUID.randomUUID().toString().replace("-", ""), Clock.systemUTC());
        TransactionTemplate template = new TransactionTemplate(transactions);
        template.executeWithoutResult(status -> {
            gateway.insert(
                    new TransferTask(
                            taskId,
                            "owner",
                            TransferKind.IMPORT,
                            TransferChunkProcessFixture.HANDLER_KEY,
                            "source-large",
                            null,
                            TransferStatus.QUEUED,
                            0,
                            0,
                            null,
                            LocalDateTime.now(Clock.systemUTC()),
                            null,
                            null,
                            0,
                            null),
                    Map.of(
                            "signal", signal.toString(),
                            "release1", release1.toString(),
                            "release2", release2.toString(),
                            "blockChunk", "2"));
            String queueId = tasks.submit(TaskSubmission.immediate("transfer.execute", taskId + ":1", taskId));
            gateway.bind(taskId, 1, queueId);
        });
    }

    private Process startWorker(long leaseMillis, long pollMillis) throws IOException {
        String javaExecutable =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path");
        if (classpath == null || classpath.isBlank()) {
            classpath = System.getProperty("java.class.path");
        }
        Path log = Files.createTempFile("transfer-worker-", ".log");
        ProcessBuilder builder =
                new ProcessBuilder(javaExecutable, "-cp", classpath, TransferProcessWorkerMain.class.getName());
        builder.redirectErrorStream(true);
        builder.redirectOutput(log.toFile());
        Map<String, String> environment = builder.environment();
        environment.put("TRANSFER_DB_URL", jdbcUrl);
        environment.put("TRANSFER_DB_USER", username);
        environment.put("TRANSFER_DB_PASSWORD", password == null ? "" : password);
        environment.put("TRANSFER_DB_SCHEMA", schema);
        environment.put("TRANSFER_LEASE_MS", Long.toString(leaseMillis));
        environment.put("TRANSFER_POLL_MS", Long.toString(pollMillis));
        Process process = builder.start();
        processes.put(process, log);
        return process;
    }

    private void await(String description, Duration timeout, BooleanSupplier condition) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            assertProcessesAlive();
            if (condition.getAsBoolean()) {
                return;
            }
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("Timed out waiting for " + description);
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for " + description, interrupted);
            }
        }
    }

    private void assertProcessesAlive() {
        for (Map.Entry<Process, Path> entry : processes.entrySet()) {
            Process process = entry.getKey();
            if (!process.isAlive()) {
                throw new AssertionError("Transfer worker exited unexpectedly with code " + process.exitValue()
                        + ", log: " + entry.getValue());
            }
        }
    }

    private static String readIfPresent(Path path) {
        try {
            return Files.exists(path) ? Files.readString(path) : null;
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private Optional<TransferRow> transfer(String taskId) {
        List<TransferRow> rows = jdbc.query(
                """
                SELECT status, queue_task_id, execution_generation, execution_epoch, checkpoint, finished_at
                FROM transfer_task WHERE id = ? AND deleted = FALSE
                """,
                (rs, rowNum) -> new TransferRow(
                        rs.getString("status"),
                        rs.getString("queue_task_id"),
                        rs.getLong("execution_generation"),
                        rs.getLong("execution_epoch"),
                        rs.getString("checkpoint"),
                        rs.getObject("finished_at", LocalDateTime.class)),
                taskId);
        return rows.stream().findFirst();
    }

    private Optional<TaskRow> queueTask(String bizId) {
        List<TaskRow> rows = jdbc.query(
                """
                SELECT id, status, attempts, claim_token, lease_until
                FROM loadup_task WHERE task_type = 'transfer.execute' AND biz_id = ?
                """,
                (rs, rowNum) -> new TaskRow(
                        rs.getString("id"),
                        rs.getString("status"),
                        rs.getInt("attempts"),
                        rs.getString("claim_token"),
                        rs.getObject("lease_until", LocalDateTime.class)),
                bizId);
        return rows.stream().findFirst();
    }

    private long markerCount(String taskId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM transfer_process_marker WHERE task_id = ?", Long.class, taskId);
        return count == null ? 0L : count;
    }

    private long queueTaskCount(String taskId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM loadup_task WHERE task_type = 'transfer.execute' AND biz_id LIKE ?",
                Long.class,
                taskId + ":%");
        return count == null ? 0L : count;
    }

    record TransferRow(
            String status,
            String queueTaskId,
            long generation,
            long epoch,
            String checkpoint,
            LocalDateTime finishedAt) {}

    record TaskRow(String id, String status, int attempts, String claimToken, LocalDateTime leaseUntil) {}

    record MarkerRow(int chunkNo, int chunkSize, String chunkDigest) {}

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {
        @Bean
        IdGenerator idGenerator() {
            return () -> UUID.randomUUID().toString().replace("-", "");
        }
    }
}
