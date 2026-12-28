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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Command to create a role. */
public record RoleCreateCommand(
        @NotBlank() @Size(max = 50) @Schema(description = "Role name")
        String roleName,

        @NotBlank() @Size(max = 50) @Pattern(regexp = "^[A-Z_]+$") @Schema(description = "Role code")
        String roleCode,

        @Schema(description = "Parent id") String parentId,

        @Schema(description = "Data scope") Short dataScope,

        @Schema(description = "Display order; smaller values appear first")
        Integer sortOrder,

        @Schema(description = "Current lifecycle status") Short status,

        @Schema(description = "Permission ids") List<String> permissionIds,

        @Schema(description = "Department ids") List<String> departmentIds,

        @Schema(description = "Remark") String remark,

        @Schema(description = "Created by") String createdBy) {
    /** Create a top-level role with default status and display order. */
    public static RoleCreateCommand root(
            String name, String code, short scope, List<String> permissions, String createdBy) {
        return new RoleCreateCommand(name, code, null, scope, null, null, permissions, null, null, createdBy);
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
