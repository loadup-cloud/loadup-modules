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
package io.github.loadup.modules.file.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.components.dfs.DfsTemplate;
import io.github.loadup.components.dfs.autoconfigure.DfsAutoConfiguration;
import io.github.loadup.components.dfs.model.FileDownloadResponse;
import io.github.loadup.components.dfs.model.FileMetadata;
import io.github.loadup.components.scheduler.ScheduledTask;
import io.github.loadup.modules.file.app.autoconfigure.FileResourceAutoConfiguration;
import io.github.loadup.modules.file.app.autoconfigure.FileUploadAutoConfiguration;
import io.github.loadup.modules.file.app.converter.FileDTOConverter;
import io.github.loadup.modules.file.app.service.FileResourceService;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileResource;
import io.github.loadup.modules.file.infrastructure.autoconfigure.FilePersistenceAutoConfiguration;
import io.github.loadup.modules.file.infrastructure.repository.FileResourceGatewayImpl;
import java.io.InputStream;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class FileAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean("databaseClock", Clock.class, Clock::systemDefaultZone)
            .withBean(IdGenerator.class, () -> () -> "file-id")
            .withConfiguration(AutoConfigurations.of(
                    FilePersistenceAutoConfiguration.class,
                    FileResourceAutoConfiguration.class,
                    FileUploadAutoConfiguration.class,
                    DfsAutoConfiguration.class));

    @Test
    void wiresDomainPortAndApplicationService() {
        runner.withBean(DfsTemplate.class, () -> mock(DfsTemplate.class)).run(context -> {
            assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(FileResourceGateway.class)
                    .hasSingleBean(FileDTOConverter.class)
                    .hasSingleBean(FileResourceService.class);
        });
    }

    @Test
    void addsDirectUploadAndMaintenanceOnlyForCapableStorage() {
        var withFiles = runner.withBean(DfsTemplate.class, () -> mock(DfsTemplate.class));
        withFiles.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(FileUploadFacade.class));
        withFiles
                .withBean(DfsDirectUpload.class, () -> mock(DfsDirectUpload.class))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(FileUploadFacade.class);
                    assertThat(context.getBeansOfType(ScheduledTask.class).values())
                            .extracting(ScheduledTask::name)
                            .contains("file.upload.maintenance", "file.resource.cleanup");
                });
    }

    @Test
    void consumerGatewayOverridesDefaultAdapter() {
        FileResourceGateway gateway = mock(FileResourceGateway.class);
        runner.withBean(FileResourceGateway.class, () -> gateway)
                .withBean(DfsTemplate.class, () -> mock(DfsTemplate.class))
                .run(context -> {
                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(FileResourceGateway.class)
                            .hasSingleBean(FileResourceService.class);
                    assertThat(context.getBean(FileResourceGateway.class)).isSameAs(gateway);
                });
    }

    @Test
    void assemblesAfterAThirdPartyDfsBinder() {
        runner.withConfiguration(AutoConfigurations.of(TestDfsBinder.class))
                .withPropertyValues("loadup.dfs.binder-type=external")
                .run(context ->
                        assertThat(context).hasSingleBean(DfsTemplate.class).hasSingleBean(FileResourceService.class));
    }

    @Test
    void skipsFileServiceWhenNoDfsTemplateIsAvailable() {
        runner.run(context -> assertThat(context)
                .hasSingleBean(FileResourceGateway.class)
                .doesNotHaveBean(FileResourceService.class));
    }

    @Test
    void respectsDisabledFeature() {
        runner.withBean(DfsTemplate.class, () -> mock(DfsTemplate.class))
                .withPropertyValues("loadup.modules.file.enabled=false")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(FileResourceGateway.class)
                        .doesNotHaveBean(FileResourceService.class));
    }

    @Test
    void stagedOutputStaysPrivateUntilItsOwnerPublishes() {
        var gateway = mock(FileResourceGateway.class);
        var dfs = mock(DfsTemplate.class);
        var service = fileService(gateway, dfs, mock(PlatformTransactionManager.class));
        when(dfs.upload(any(), any())).thenAnswer(call -> {
            call.<BiConsumer<String, String>>getArgument(1).accept("local", "storage");
            return new FileMetadata("storage", "name", 0, "text/plain", "local", null, Map.of(), Instant.EPOCH);
        });
        String id = service.stageOutput("owner", "name", "text/plain", 0, InputStream.nullInputStream());
        var stored = ArgumentCaptor.forClass(FileResource.class);
        verify(gateway).insert(stored.capture());
        assertThat(stored.getValue().state()).isEqualTo("UPLOADING");
        verify(gateway).finishUpload(ArgumentMatchers.argThat(file -> "STAGED".equals(file.state())));
        when(gateway.find(id)).thenReturn(Optional.of(stored.getValue()));
        Assertions.assertThatThrownBy(() -> service.download(id, "owner", false))
                .isInstanceOf(CommonException.class);
        service.publishStaged(id, "owner");
        verify(gateway).publishStaged(id, "owner");
    }

    @Test
    void ambiguousPublicationMustNotDeleteTheObject() {
        var gateway = mock(FileResourceGateway.class);
        var dfs = mock(DfsTemplate.class);
        var service = fileService(gateway, dfs, mock(PlatformTransactionManager.class));
        when(dfs.upload(any(), any())).thenAnswer(call -> {
            call.<BiConsumer<String, String>>getArgument(1).accept("local", "storage");
            verify(gateway).insert(ArgumentMatchers.argThat(file -> "UPLOADING".equals(file.state())));
            return new FileMetadata("storage", "name", 0, "text/plain", "local", null, Map.of(), Instant.EPOCH);
        });
        Mockito.doThrow(new IllegalStateException("publication result unknown"))
                .when(gateway)
                .finishUpload(any());
        Assertions.assertThatThrownBy(
                        () -> service.upload("owner", "name", "text/plain", 0, InputStream.nullInputStream()))
                .isInstanceOf(IllegalStateException.class);
        verify(dfs, never()).delete(any());
    }

    @Test
    void downloadUsesTheFixedStorageNamespace() {
        var gateway = mock(FileResourceGateway.class);
        var dfs = mock(DfsTemplate.class);
        var now = LocalDateTime.of(2026, 1, 1, 0, 0);
        var file =
                new FileResource("file", "owner", "storage", "name", "text/plain", 0, "database", "ACTIVE", now, now);
        when(gateway.find("file")).thenReturn(Optional.of(file));
        var metadata = new FileMetadata("storage", "name", 0, "text/plain", "database", null, Map.of(), Instant.EPOCH);
        var content = InputStream.nullInputStream();
        when(dfs.download("storage")).thenReturn(new FileDownloadResponse(metadata, content, 0));
        var service = fileService(gateway, dfs, mock(PlatformTransactionManager.class));
        var download = service.download("file", "owner", false);
        assertThat(download.storageId()).isEqualTo("storage");
        assertThat(download.content()).isSameAs(content);
        assertThat(download.contentLength()).isZero();
        verify(dfs).download("storage");
    }

    @Test
    void fileAggregatePreservesAssignedIdAndInsertMapping() {
        var jdbc = mock(JdbcTemplate.class);
        var gateway = new FileResourceGatewayImpl(jdbc, Clock.systemUTC());
        var now = LocalDateTime.of(2026, 1, 1, 0, 0);
        var file =
                new FileResource("file", "owner", "storage", "name", "text/plain", 7, "database", "ACTIVE", now, now);
        gateway.insert(file);
        verify(jdbc)
                .update(
                        ArgumentMatchers.contains("INSERT INTO file_resource"),
                        ArgumentMatchers.eq(file.id()),
                        ArgumentMatchers.eq(file.ownerId()),
                        ArgumentMatchers.eq(file.storageId()),
                        ArgumentMatchers.eq(file.filename()),
                        ArgumentMatchers.eq(file.contentType()),
                        ArgumentMatchers.eq(file.size()),
                        ArgumentMatchers.eq(file.provider()),
                        ArgumentMatchers.eq(file.state()),
                        ArgumentMatchers.eq(now),
                        ArgumentMatchers.any(LocalDateTime.class));
    }

    @Test
    void leavesDurableIntentForCleanupAfterOuterRollback() throws Exception {
        var gateway = mock(FileResourceGateway.class);
        var dfs = mock(DfsTemplate.class);
        var manager = transactionManager();
        var service = fileService(gateway, dfs, manager);
        when(dfs.upload(any(), any())).thenAnswer(call -> {
            call.<BiConsumer<String, String>>getArgument(1).accept("local", "storage");
            return new FileMetadata("storage", "name", 0, "text/plain", "local", null, Map.of(), Instant.EPOCH);
        });

        new TransactionTemplate(manager).executeWithoutResult(status -> {
            service.upload("owner", "name", "text/plain", 0, InputStream.nullInputStream());
            verify(dfs, never()).delete("storage");
            status.setRollbackOnly();
        });

        verify(dfs, never()).delete("storage");
        verify(gateway).insert(ArgumentMatchers.argThat(file -> "UPLOADING".equals(file.state())));
    }

    @Test
    void deletesOnlyAfterSuccessfulCommit() throws Exception {
        var gateway = mock(FileResourceGateway.class);
        var dfs = mock(DfsTemplate.class);
        var manager = transactionManager();
        var service = fileService(gateway, dfs, manager);

        new TransactionTemplate(manager).executeWithoutResult(status -> {
            service.cleanup("file-id");
            status.setRollbackOnly();
        });
        verifyNoInteractions(gateway, dfs);

        var now = LocalDateTime.of(2026, 1, 1, 0, 0);
        when(gateway.find("file-id"))
                .thenReturn(Optional.of(new FileResource(
                        "file-id", "owner", "storage", "name", "text/plain", 0, "local", "PENDING_DELETE", now, now)));
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            service.cleanup("file-id");
            verifyNoInteractions(dfs);
        });

        verify(dfs).delete("storage");
        verify(gateway).markDeleted("file-id");
    }

    private static DataSourceTransactionManager transactionManager() throws Exception {
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);
        return new DataSourceTransactionManager(dataSource);
    }

    private static FileResourceService fileService(
            FileResourceGateway gateway, DfsTemplate dfs, PlatformTransactionManager manager) {
        return new FileResourceService(
                gateway, dfs, mock(FileDTOConverter.class), Clock.systemUTC(), () -> "file-id", manager);
    }

    @AutoConfiguration(before = DfsAutoConfiguration.class)
    @ConditionalOnProperty(prefix = "loadup.dfs", name = "binder-type", havingValue = "external")
    static class TestDfsBinder {
        @Bean
        DfsTemplate dfsTemplate() {
            return mock(DfsTemplate.class);
        }
    }
}
