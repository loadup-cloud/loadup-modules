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
import io.github.loadup.modules.upms.app.service.VerificationCodeService;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import java.time.Clock;
import java.time.LocalDateTime;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/** Login strategy authenticating by mobile number and password. */
@Component
public class MobileLoginStrategy implements LoginStrategy {
    private final Clock clock;

    private final UserGateway userGateway;
    private final VerificationCodeService verificationCodeService;

    public MobileLoginStrategy(UserGateway userGateway, VerificationCodeService verificationCodeService, Clock clock) {
        this.clock = clock;
        this.userGateway = userGateway;
        this.verificationCodeService = verificationCodeService;
    }

    @Override
    public String getLoginType() {
        return LoginType.MOBILE;
    }

    @Override
    public AuthenticatedUserDTO authenticate(LoginCredentials credentials) {

        if (StringUtils.isBlank(credentials.getMobile())) {
            throw new CommonException(UpmsResultCodeEnum.MOBILE_IS_REQUIRED);
        }
        if (StringUtils.isBlank(credentials.getSmsCode())) {
            throw new CommonException(UpmsResultCodeEnum.VERIFICATION_CODE_IS_REQUIRED);
        }

        boolean valid = verificationCodeService.verifySmsCode(credentials.getMobile(), credentials.getSmsCode());
        if (!valid) {
            throw new CommonException(UpmsResultCodeEnum.VERIFICATION_CODE_IS_INVALID_OR_EXPIRED);
        }

        User user = userGateway
                .findByMobile(credentials.getMobile())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS));

        if (!user.isActive()) {
            throw new CommonException(UpmsResultCodeEnum.ACCOUNT_IS_LOCKED_OR_DISABLED);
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
