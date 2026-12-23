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

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.upms.client.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Public registration never accepts department, role or verification flags. */
public record UserRegisterCommand(
        @NotBlank @Size(min = 3, max = 30) @Pattern(regexp = "^[a-zA-Z0-9_]+$") @Schema(description = "Username")
        String username,

        @NotBlank @ValidPassword
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(description = "Password", accessMode = Schema.AccessMode.WRITE_ONLY)
        String password,

        @Size(max = 50) @Schema(description = "Nickname, defaults to username")
        String nickname,

        @Email @Size(max = 100) @Schema(description = "Unverified email")
        String email,

        @Pattern(regexp = "^1[3-9]\\d{9}$") @Schema(description = "Unverified mobile")
        String mobile) {
    public UserRegisterCommand {
        username = normalize(username);
        nickname = normalize(nickname);
        email = normalize(email);
        mobile = normalize(mobile);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
