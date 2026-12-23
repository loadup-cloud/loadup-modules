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

import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.service.UserPermissionService;
import io.github.loadup.modules.upms.domain.service.UserPermissionService.Authorities;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Load both authority sets after credential verification and login accounting. */
@Service
public class LoginAuthorizationService {
    private final UserGateway users;
    private final UserPermissionService permissions;

    public LoginAuthorizationService(UserGateway users, UserPermissionService permissions) {
        this.users = users;
        this.permissions = permissions;
    }

    @AuthorizationSnapshot
    public Optional<Authorities> load(String userId) {
        return users.findById(userId).filter(User::isActive).map(user -> permissions.authorities(user.getId()));
    }
}
