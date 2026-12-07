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
package io.github.loadup.modules.file.domain.model;

import io.github.loadup.commons.json.ToStringAsJson;
import java.time.LocalDateTime;

/**
 * Stored file resource.
 *
 * @param id resource identifier
 * @param ownerId owner user identifier
 * @param storageId storage object identifier
 * @param filename original filename
 * @param contentType MIME content type
 * @param size file length in bytes
 * @param provider storage provider
 * @param state resource state
 * @param createdAt creation time
 * @param updatedAt last update time
 */
public record FileResource(
        String id,
        String ownerId,
        String storageId,
        String filename,
        String contentType,
        long size,
        String provider,
        String state,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
