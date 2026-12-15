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

import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.task.JdbcTaskRepository;
import io.github.loadup.components.task.TaskDispatcher;
import io.github.loadup.components.task.TaskProperties;
import io.github.loadup.components.task.TaskWorker;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.dto.FileReferenceDTO;
import io.github.loadup.modules.file.client.dto.FileResourceDTO;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.transfer.app.config.TransferTaskProperties;
import io.github.loadup.modules.transfer.app.service.TransferExecutionHandler;
import io.github.loadup.modules.transfer.app.service.TransferTaskService;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.infrastructure.repository.TransferGatewayImpl;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;

public final class TransferProcessWorkerMain {
    private TransferProcessWorkerMain() {}

    public static void main(String[] args) throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setUrl(requireEnv("TRANSFER_DB_URL"));
        dataSource.setUsername(requireEnv("TRANSFER_DB_USER"));
        dataSource.setPassword(optionalEnv("TRANSFER_DB_PASSWORD"));
        dataSource.setSchema(requireEnv("TRANSFER_DB_SCHEMA"));

        JdbcTransactionManager transactions = new JdbcTransactionManager(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        IdGenerator ids = () -> UUID.randomUUID().toString().replace("-", "");
        Clock clock = Clock.systemUTC();

        TaskProperties properties = new TaskProperties();
        properties.setWorkerEnabled(true);
        properties.setLease(Duration.ofMillis(Long.parseLong(requireEnv("TRANSFER_LEASE_MS"))));
        properties.setRetryDelay(Duration.ofMillis(100));
        properties.setPollInterval(Duration.ofMillis(Long.parseLong(requireEnv("TRANSFER_POLL_MS"))));
        properties.setMaxAttempts(5);
        properties.setBatchSize(10);

        JdbcTaskRepository repository = new JdbcTaskRepository(dataSource, transactions, properties, ids);
        TransferGateway gateway = new TransferGatewayImpl(jdbc, ids, clock);
        TransferTaskService service = new TransferTaskService(
                gateway,
                new ProcessFileFacade(),
                List.of(new TransferChunkProcessHandler(jdbc)),
                new TransferTaskProperties(),
                null,
                clock,
                ids,
                transactions,
                null,
                repository);
        TaskDispatcher dispatcher =
                new TaskDispatcher(repository, properties, List.of(new TransferExecutionHandler(service)), null);
        TaskWorker worker = new TaskWorker(dispatcher, properties);
        worker.start();
        if (!worker.isRunning()) {
            throw new IllegalStateException("Transfer task worker did not start");
        }
        System.in.read();
        worker.stop();
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing worker process environment: " + name);
        }
        return value;
    }

    private static String optionalEnv(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }

    private static final class ProcessFileFacade implements FileResourceFacade {
        @Override
        public FileResourceDTO upload(
                String ownerId, String filename, String contentType, long size, InputStream content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileResourceDTO get(String id, String actorId, boolean admin) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileDownload download(String id, String actorId, boolean admin) {
            return new FileDownload(id, TransferChunkProcessFixture.stream(), TransferChunkProcessFixture.TOTAL_BYTES);
        }

        @Override
        public PageDTO<FileResourceDTO> list(String actorId, boolean admin, String ownerId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileReferenceDTO attach(
                String id, String actorId, boolean admin, String referenceType, String referenceId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void detach(String id, String actorId, boolean admin, String referenceType, String referenceId) {}

        @Override
        public List<FileReferenceDTO> references(String id, String actorId, boolean admin) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void requestDeletion(String id, String actorId, boolean admin) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int cleanupPending(int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void cleanup(String id) {
            throw new UnsupportedOperationException();
        }
    }
}
