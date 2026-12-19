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
import io.github.loadup.commons.json.DiagnosticHidden;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.upms.client.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Command to reset a user's password using a verification code. */
public class UserPasswordResetCommand {

    @NotBlank @Size(max = 50) @Schema(description = "Username")
    private String username;

    @NotBlank @Pattern(regexp = "[0-9]{6}") @Schema(description = "Six-digit verification code", accessMode = Schema.AccessMode.WRITE_ONLY)
    @DiagnosticHidden
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String verificationCode;

    @NotBlank() @Schema(
            description = "New password: at least 8 Unicode characters, at most 72 UTF-8 bytes",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    @DiagnosticHidden
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @ValidPassword
    private String newPassword;

    @NotBlank() @Schema(description = "Confirmation of the new password", accessMode = Schema.AccessMode.WRITE_ONLY)
    @DiagnosticHidden
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String confirmPassword;

    /** Verification type: EMAIL or SMS */
    @Schema(description = "Verification type")
    private String verificationType;

    public UserPasswordResetCommand(
            String username,
            String verificationCode,
            String newPassword,
            String confirmPassword,
            String verificationType) {
        this.username = username;
        this.verificationCode = verificationCode;
        this.newPassword = newPassword;
        this.confirmPassword = confirmPassword;
        this.verificationType = verificationType;
    }

    public UserPasswordResetCommand() {}

    public String getUsername() {
        return this.username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getVerificationCode() {
        return this.verificationCode;
    }

    public void setVerificationCode(String verificationCode) {
        this.verificationCode = verificationCode;
    }

    public String getNewPassword() {
        return this.newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }

    public String getConfirmPassword() {
        return this.confirmPassword;
    }

    public void setConfirmPassword(String confirmPassword) {
        this.confirmPassword = confirmPassword;
    }

    public String getVerificationType() {
        return this.verificationType;
    }

    public void setVerificationType(String verificationType) {
        this.verificationType = verificationType;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
