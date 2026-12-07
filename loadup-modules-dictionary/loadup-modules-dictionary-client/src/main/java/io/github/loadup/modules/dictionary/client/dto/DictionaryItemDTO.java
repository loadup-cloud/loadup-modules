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
package io.github.loadup.modules.dictionary.client.dto;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/**
 * Data transfer object describing a dictionary item.
 *
 * @param id resource identifier
 * @param typeId dictionary type id
 * @param value item value
 * @param label item label
 * @param description description
 * @param sortOrder display order
 * @param enabled whether the item is enabled
 * @param createdAt creation time
 * @param updatedAt last update time
 */
public record DictionaryItemDTO(
        @Schema(description = "Resource identifier") String id,
        @Schema(description = "Type id") String typeId,
        @Schema(description = "Value") String value,
        @Schema(description = "Label") String label,
        @Schema(description = "Description") String description,

        @Schema(description = "Display order; smaller values appear first")
        int sortOrder,

        @Schema(description = "Whether the resource is enabled")
        boolean enabled,

        @Schema(description = "Creation time in the application local time zone")
        LocalDateTime createdAt,

        @Schema(description = "Last update time in the application local time zone")
        LocalDateTime updatedAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
