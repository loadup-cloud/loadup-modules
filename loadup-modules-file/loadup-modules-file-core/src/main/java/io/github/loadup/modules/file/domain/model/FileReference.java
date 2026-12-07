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
 * Link between a file and a business object.
 *
 * @param id reference identifier
 * @param fileId file identifier
 * @param referenceType business reference type
 * @param referenceId business reference identifier
 * @param createdAt creation time
 */
public record FileReference(
        String id, String fileId, String referenceType, String referenceId, LocalDateTime createdAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
