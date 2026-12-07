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
package io.github.loadup.modules.dictionary.web;

import io.github.loadup.components.runtime.mapping.LoadUpMapStructConfig;
import io.github.loadup.modules.dictionary.client.dto.DictionaryItemDTO;
import io.github.loadup.modules.dictionary.client.dto.DictionaryOptionDTO;
import java.util.List;
import org.mapstruct.Mapper;

/** Maps dictionary items to selectable option views. */
@Mapper(config = LoadUpMapStructConfig.class)
public interface DictionaryWebConverter {
    DictionaryOptionDTO toOption(DictionaryItemDTO value);

    List<DictionaryOptionDTO> toOptions(List<DictionaryItemDTO> values);
}
