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
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.service.OAuthRegistrationService;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthProvider;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthUserInfo;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.model.UserOAuthBinding;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Login strategy authenticating through an external OAuth provider. */
@Component
public class OAuthLoginStrategy implements LoginStrategy {
    private final UpmsDTOConverter converter;
    private final Clock clock;

    private final Map<String, OAuthProvider> providerMap = new ConcurrentHashMap<>();
    private final UserOAuthBindingGateway bindingGateway;
    private final UserGateway userGateway;
    private final OAuthRegistrationService registration;

    public OAuthLoginStrategy(
            List<OAuthProvider> providers,
            UserOAuthBindingGateway bindingGateway,
            UserGateway userGateway,
            OAuthRegistrationService registration,
            UpmsDTOConverter converter,
            Clock clock) {
        this.converter = converter;
        this.clock = clock;
        this.bindingGateway = bindingGateway;
        this.userGateway = userGateway;
        this.registration = registration;

        if (providers != null && !providers.isEmpty()) {
            providers.forEach(provider -> {
                providerMap.put(provider.getProviderName(), provider);
                LogUtil.info(OAuthLoginStrategy.class, "Registered OAuth provider: {}", provider.getProviderName());
            });
        }
    }

    @Override
    public String getLoginType() {
        return LoginType.OAUTH;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AuthenticatedUserDTO authenticate(LoginCredentials credentials) {

        if (StringUtils.isBlank(credentials.getProvider())
                || credentials.getProvider().length() > 32) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_FAILED);
        }
        if (StringUtils.isBlank(credentials.getCode())) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_FAILED);
        }

        OAuthProvider provider = providerMap.get(credentials.getProvider());
        if (provider == null) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_NOT_ALLOWED);
        }

        OAuthToken token = provider.exchangeToken(credentials.getCode(), credentials.getRedirectUri());

        if (token == null || StringUtils.isBlank(token.getAccessToken())) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_FAILED);
        }
        OAuthUserInfo oauthUser = provider.getUserInfo(token.getAccessToken());

        if (oauthUser == null
                || StringUtils.isBlank(oauthUser.getOpenId())
                || oauthUser.getOpenId().length() > 128
                || !oauthUser.getOpenId().equals(oauthUser.getOpenId().strip())) {
            throw new CommonException(UpmsResultCodeEnum.OPERATION_FAILED);
        }
        Optional<UserOAuthBinding> binding =
                bindingGateway.findByProviderAndOpenId(credentials.getProvider(), oauthUser.getOpenId());

        if (binding.isPresent()) {
            return loginBound(binding.get(), credentials, oauthUser);
        }
        try {
            var user = registration.register(oauthUser, credentials.getProvider(), token);
            return converter.toOAuthLogin(user, user.getAvatar(), true);
        } catch (DuplicateKeyException collision) {
            return afterConflict(credentials, oauthUser, collision);
        } catch (CommonException failure) {
            // A competing registration can also commit before the uniqueness pre-check.
            var code = failure.getResultCode();
            if (code != UpmsResultCodeEnum.USERNAME_ALREADY_EXISTS
                    && code != UpmsResultCodeEnum.EMAIL_IS_ALREADY_REGISTERED
                    && code != UpmsResultCodeEnum.PHONE_NUMBER_IS_ALREADY_REGISTERED) {
                throw failure;
            }
            return afterConflict(credentials, oauthUser, failure);
        }
    }

    private AuthenticatedUserDTO afterConflict(LoginCredentials credentials, OAuthUserInfo oauthUser, Throwable cause) {
        // The losing registration has rolled back. Never match an account by contact or username.
        var winner = bindingGateway
                .findByProviderAndOpenId(credentials.getProvider(), oauthUser.getOpenId())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.OPERATION_FAILED, cause));
        return loginBound(winner, credentials, oauthUser);
    }

    private AuthenticatedUserDTO loginBound(
            UserOAuthBinding binding, LoginCredentials credentials, OAuthUserInfo oauthUser) {
        User user = userGateway
                .findById(binding.getUserId())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.OPERATION_FAILED));

        if (!user.isActive()) {
            throw new CommonException(UpmsResultCodeEnum.ACCOUNT_IS_LOCKED_OR_DISABLED);
        }

        if (!userGateway.recordLoginSuccess(user, credentials.getIpAddress(), LocalDateTime.now(clock))) {
            throw new CommonException(UpmsResultCodeEnum.INVALID_LOGIN_CREDENTIALS);
        }

        return converter.toOAuthLogin(user, oauthUser.getAvatar(), false);
    }
}
