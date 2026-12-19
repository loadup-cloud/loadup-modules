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
package io.github.loadup.modules.upms.app.strategy;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.autoconfigure.UpmsSecurityProperties;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Login strategy authenticating by username and password. */
@Component
public class PasswordLoginStrategy implements LoginStrategy {
    private final Clock clock;

    private final UserGateway userGateway;
    private final PasswordEncoder passwordEncoder;
    private final UpmsSecurityProperties securityProperties;

    public PasswordLoginStrategy(
            UserGateway userGateway,
            PasswordEncoder passwordEncoder,
            UpmsSecurityProperties securityProperties,
            Clock clock) {
        this.clock = clock;
        this.userGateway = userGateway;
        this.passwordEncoder = passwordEncoder;
        this.securityProperties = securityProperties;
    }

    @Override
    public String getLoginType() {
        return LoginType.PASSWORD;
    }

    @Override
    public AuthenticatedUserDTO authenticate(LoginCredentials credentials) {

        User user = userGateway
                .findByUsername(credentials.getUsername())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS));

        if (user.temporaryLockExpired(
                LocalDateTime.now(clock), securityProperties.getLogin().getLockDuration())) {
            userGateway.releaseExpiredLock(user.getId(), user.getLockedTime());
            // A concurrent unlock, disable or manual lock may have won the conditional update.
            user = userGateway
                    .findById(user.getId())
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS));
        }
        if (!Boolean.TRUE.equals(user.getAccountNonLocked())) {
            throw new CommonException(UpmsResultCodeEnum.ACCOUNT_IS_LOCKED);
        }
        if (!user.isActive()) {
            throw new CommonException(UpmsResultCodeEnum.ACCOUNT_IS_LOCKED_OR_DISABLED);
        }

        if (!passwordEncoder.matches(credentials.getPassword(), user.getPassword())) {
            var login = securityProperties.getLogin();
            if (Boolean.TRUE.equals(login.getEnableFailureTracking())) {
                userGateway.recordLoginFailure(user.getId(), user.getPassword(), login.getMaxFailAttempts());
            }
            throw new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS);
        }

        if (!userGateway.recordLoginSuccess(user, credentials.getIpAddress(), LocalDateTime.now(clock))) {
            throw new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS);
        }

        return AuthenticatedUserDTO.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .email(user.getEmail())
                .mobile(user.getMobile())
                .newUser(false)
                .build();
    }
}
