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
package io.github.loadup.modules.upms.app.service;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.autoconfigure.RegistrationProperties;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import java.util.List;
import org.springframework.stereotype.Component;

/** Host-controlled defaults shared by password and OAuth registration. */
@Component
public class RegistrationPolicy {
    private final RegistrationProperties settings;
    private final RoleGateway roles;

    public RegistrationPolicy(RegistrationProperties settings, RoleGateway roles) {
        this.settings = settings;
        this.roles = roles;
    }

    String requireDepartmentId() {
        if (!settings.enabled()) {
            throw new CommonException(UpmsResultCodeEnum.REGISTRATION_DISABLED);
        }
        return settings.defaultDepartmentId();
    }

    List<String> initialRoleIds() {
        var code = settings.defaultRoleCode();
        if (code == null) {
            return List.of();
        }
        // The membership write locks the role and checks its current status in this transaction.
        var role = roles.findByRoleCode(code)
                .filter(value -> code.equals(value.getRoleCode()))
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.ROLE_NOT_FOUND));
        return List.of(role.getId());
    }
}
