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
package io.github.loadup.modules.file.app.autoconfigure;

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.components.scheduler.ScheduledTask;
import io.github.loadup.modules.file.app.port.FileUploadPort;
import io.github.loadup.modules.file.app.service.FileUploadMaintenance;
import io.github.loadup.modules.file.app.service.FileUploadService;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

/** Auto-configures direct file uploads. */
@AutoConfiguration(after = FileResourceAutoConfiguration.class)
@ConditionalOnSingleCandidate(DataSource.class)
@ConditionalOnBean({FileResourceGateway.class, DfsDirectUpload.class})
@ConditionalOnProperty(prefix = "loadup.modules.file", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FileUploadAutoConfiguration {
    @Bean
    FileUploadStore fileUploadStore(DataSource source) {
        return new FileUploadStore(source);
    }

    @Bean
    @ConditionalOnMissingBean(FileUploadFacade.class)
    FileUploadService fileUploadService(
            FileUploadPort uploads, DfsDirectUpload storage, Clock clock, PlatformTransactionManager manager) {
        return new FileUploadService(uploads, storage, clock, manager);
    }

    @Bean
    ScheduledTask fileUploadMaintenance(
            FileUploadPort uploads,
            FileResourceGateway files,
            DfsDirectUpload storage,
            Clock clock,
            IdGenerator ids,
            PlatformTransactionManager transactionManager) {
        return new FileUploadMaintenance(uploads, files, storage, clock, ids, transactionManager);
    }
}
