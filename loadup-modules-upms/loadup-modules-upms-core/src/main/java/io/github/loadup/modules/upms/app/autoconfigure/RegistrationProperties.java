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
package io.github.loadup.modules.upms.app.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Registration is opt-in. The host owns all initial membership choices. */
@ConfigurationProperties(prefix = "loadup.modules.upms.registration", ignoreUnknownFields = false)
public record RegistrationProperties(boolean enabled, String defaultDepartmentId, String defaultRoleCode) {
    public RegistrationProperties {
        if (enabled
                && (defaultDepartmentId == null
                        || defaultDepartmentId.isBlank()
                        || defaultDepartmentId.length() > 64
                        || !defaultDepartmentId.equals(defaultDepartmentId.strip()))) {
            throw new IllegalArgumentException("Registration requires a valid default department ID");
        }
        if (enabled && defaultRoleCode != null && !defaultRoleCode.matches("[A-Z_]{1,50}")) {
            throw new IllegalArgumentException("Invalid registration default role code");
        }
    }
}
