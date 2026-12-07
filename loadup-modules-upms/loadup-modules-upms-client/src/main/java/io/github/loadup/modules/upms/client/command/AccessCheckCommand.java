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
package io.github.loadup.modules.upms.client.command;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Command describing an access check against a permission.
 *
 * @param userId user id
 * @param permissionCode permission code
 * @param resourceOwnerUserId owner of the target resource
 * @param resourceDepartmentId department owning the target resource
 */
public record AccessCheckCommand(
        @Schema(description = "User id") String userId,
        @Schema(description = "Permission code") String permissionCode,
        @Schema(description = "Resource owner user id") String resourceOwnerUserId,
        @Schema(description = "Resource department id") String resourceDepartmentId) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
