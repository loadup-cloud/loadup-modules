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
package io.github.loadup.modules.file.client.dto;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/**
 * Data transfer object describing a stored file resource.
 *
 * @param id resource identifier
 * @param ownerId owner user identifier
 * @param storageId storage object identifier
 * @param filename original filename
 * @param contentType MIME content type
 * @param size file length in bytes
 * @param provider storage provider
 * @param state resource state
 * @param createdAt creation time in the application local time zone
 * @param updatedAt last update time in the application local time zone
 */
public record FileResourceDTO(
        @Schema(description = "Resource identifier") String id,
        @Schema(description = "Owner user identifier") String ownerId,
        @Schema(description = "Storage object identifier") String storageId,
        @Schema(description = "Original filename") String filename,
        @Schema(description = "MIME content type") String contentType,
        @Schema(description = "File length in bytes") long size,
        @Schema(description = "Provider") String provider,
        @Schema(description = "State") String state,

        @Schema(description = "Creation time in the application local time zone")
        LocalDateTime createdAt,

        @Schema(description = "Last update time in the application local time zone")
        LocalDateTime updatedAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
