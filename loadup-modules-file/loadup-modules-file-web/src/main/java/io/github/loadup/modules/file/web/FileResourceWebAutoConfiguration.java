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
package io.github.loadup.modules.file.web;

import io.github.loadup.modules.file.app.autoconfigure.FileResourceAutoConfiguration;
import io.github.loadup.modules.file.app.autoconfigure.FileUploadAutoConfiguration;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/** Auto-configures file web endpoints. */
@Import(FileWebConverterImpl.class)
@AutoConfiguration(after = {FileResourceAutoConfiguration.class, FileUploadAutoConfiguration.class})
@ConditionalOnBean(FileResourceFacade.class)
public class FileResourceWebAutoConfiguration {
    @Bean
    public FileResourceController fileResourceController(
            FileResourceFacade service, FileWebConverter converter, ObjectProvider<FileUploadFacade> uploads) {
        return new FileResourceController(service, converter, uploads.getIfAvailable() != null);
    }

    @Bean
    @ConditionalOnBean(FileUploadFacade.class)
    @ConditionalOnMissingBean(FileUploadController.class)
    public FileUploadController fileUploadController(FileUploadFacade uploads) {
        return new FileUploadController(uploads);
    }
}
