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
package io.github.loadup.modules.upms.client.dto;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/**
 * One login history entry.
 *
 * @param id resource identifier
 * @param loginAt login time
 * @param ipAddress client IP address
 * @param success whether the login succeeded
 * @param loginType login type
 */
public record LoginEntryDTO(
        @Schema(description = "Resource identifier") String id,
        @Schema(description = "Login at") LocalDateTime loginAt,
        @Schema(description = "Ip address") String ipAddress,
        @Schema(description = "Success") boolean success,
        @Schema(description = "Login type") String loginType) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
