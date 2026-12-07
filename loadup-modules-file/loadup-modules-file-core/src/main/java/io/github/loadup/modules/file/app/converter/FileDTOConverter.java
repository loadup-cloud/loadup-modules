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
package io.github.loadup.modules.file.app.converter;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.components.runtime.mapping.LoadUpMapStructConfig;
import io.github.loadup.modules.file.client.dto.FileReferenceDTO;
import io.github.loadup.modules.file.client.dto.FileResourceDTO;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import java.util.List;
import org.mapstruct.Mapper;

/** Maps file domain models to client DTOs. */
@Mapper(config = LoadUpMapStructConfig.class)
public interface FileDTOConverter {
    FileResourceDTO toDTO(FileResource value);

    FileReferenceDTO toDTO(FileReference value);

    List<FileReferenceDTO> toReferenceDTOs(List<FileReference> values);

    default PageDTO<FileResourceDTO> toPageDTO(PageResult<FileResource> value) {
        return PageDTO.of(value.map(this::toDTO));
    }
}
