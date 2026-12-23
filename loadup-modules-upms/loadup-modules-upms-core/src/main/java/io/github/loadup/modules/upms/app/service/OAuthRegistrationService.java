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
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthUserInfo;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.validation.PasswordPolicy;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.modules.upms.domain.model.User;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The local registration transaction begins only after the provider calls have completed. */
@Service
public class OAuthRegistrationService {
    private final UserProvisioning provisioning;
    private final RegistrationPolicy policy;
    private final UserGateway userGateway;
    private final UserOAuthBindingGateway bindingGateway;
    private final ObjectProvider<Validator> validators;
    private final UpmsDTOConverter converter;
    private final Clock clock;

    public OAuthRegistrationService(
            RegistrationPolicy policy,
            UserProvisioning provisioning,
            UserGateway userGateway,
            UserOAuthBindingGateway bindingGateway,
            ObjectProvider<Validator> validators,
            UpmsDTOConverter converter,
            Clock clock) {
        this.converter = converter;
        this.provisioning = provisioning;
        this.policy = policy;
        this.userGateway = userGateway;
        this.bindingGateway = bindingGateway;
        this.validators = validators;
        this.clock = clock;
    }

    @Transactional
    public User register(OAuthUserInfo oauthUser, String provider, OAuthToken token) {
        var departmentId = policy.requireDepartmentId();
        var nickname = optional(oauthUser.getNickname(), 50);
        var avatar = optional(oauthUser.getAvatar(), 255);
        var email = contact("email", oauthUser.getEmail());
        var mobile = contact("mobile", oauthUser.getMobile());
        String username = provider
                + "_"
                + oauthUser
                        .getOpenId()
                        .substring(0, Math.min(8, oauthUser.getOpenId().length()));

        int suffix = 1;
        String finalUsername = username;
        while (userGateway.existsByUsername(finalUsername)) {
            finalUsername = username + "_" + suffix++;
        }

        // This local credential is never returned to the OAuth caller.
        String password = UUID.randomUUID() + "Aa1!";
        PasswordPolicy.STRONG.requireValid(password);
        var profile = new UserRegisterCommand(finalUsername, password, nickname, email, mobile);
        var command = converter.toOAuthRegistration(profile, avatar, departmentId, policy.initialRoleIds());
        var user = provisioning.create(command, oauthUser.isEmailVerified(), oauthUser.isMobileVerified());
        var now = LocalDateTime.now(clock);
        var expiry = token.getExpiresIn() == null ? null : now.plusSeconds(token.getExpiresIn());
        bindingGateway.save(converter.toOAuthBinding(
                user, provider, oauthUser.getOpenId(), optional(oauthUser.getUnionId(), 128), token, now, expiry));
        return user;
    }

    private String contact(String property, String raw) {
        String value = StringUtils.stripToNull(raw);
        if (value != null
                && !validators
                        .getObject()
                        .validateValue(UserRegisterCommand.class, property, value)
                        .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_FAILED);
        }
        return value;
    }

    private static String optional(String raw, int max) {
        String value = StringUtils.stripToNull(raw);
        return value != null && value.length() <= max ? value : null;
    }
}
