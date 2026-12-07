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
package io.github.loadup.modules.upms.client.query;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Query for reading sensitive user profile fields.
 *
 * @param id user id
 * @param purpose stated reason for the read
 */
public record UserSensitiveQuery(
        @Schema(description = "Resource identifier") @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String id,

        @Schema(description = "Purpose") @NotNull SensitiveReadPurpose purpose) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
