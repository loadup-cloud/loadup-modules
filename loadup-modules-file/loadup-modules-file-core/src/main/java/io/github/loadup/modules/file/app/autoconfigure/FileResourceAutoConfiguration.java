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
package io.github.loadup.modules.file.app.autoconfigure;

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.dfs.DfsTemplate;
import io.github.loadup.components.dfs.autoconfigure.DfsAutoConfiguration;
import io.github.loadup.components.scheduler.ScheduledTask;
import io.github.loadup.modules.file.app.converter.FileDTOConverter;
import io.github.loadup.modules.file.app.converter.FileDTOConverterImpl;
import io.github.loadup.modules.file.app.service.FileResourceService;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.infrastructure.autoconfigure.FilePersistenceAutoConfiguration;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;

@Import(FileDTOConverterImpl.class)
/** Auto-configures file resource services. */
@AutoConfiguration(after = {FilePersistenceAutoConfiguration.class, DfsAutoConfiguration.class})
@ConditionalOnSingleCandidate(DataSource.class)
@ConditionalOnBean({FileResourceGateway.class, DfsTemplate.class})
@ConditionalOnProperty(prefix = "loadup.modules.file", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FileResourceAutoConfiguration {

    @Bean
    public ScheduledTask fileResourceCleanup(FileResourceFacade files) {
        return new ScheduledTask() {
            @Override
            public String name() {
                return "file.resource.cleanup";
            }

            @Override
            public String defaultCron() {
                return "45 * * * * *";
            }

            @Override
            public void execute() {
                try {
                    files.cleanupPending(100);
                } finally {
                    files.purgeStaged(100);
                }
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean(FileResourceFacade.class)
    public FileResourceService fileResourceService(
            FileResourceGateway repository,
            DfsTemplate dfs,
            FileDTOConverter converter,
            Clock clock,
            IdGenerator ids,
            PlatformTransactionManager transactionManager) {
        return new FileResourceService(repository, dfs, converter, clock, ids, transactionManager);
    }
}
