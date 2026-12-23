/*
 * Copyright (C) 2026 LoadUp Cloud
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
package io.github.loadup.modules.upms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.service.OAuthRegistrationService;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.OAuthLoginStrategy;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthProvider;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthUserInfo;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.model.UserOAuthBinding;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class OAuthLoginStrategyTest {
    private final OAuthProvider provider = mock(OAuthProvider.class);
    private final UserOAuthBindingGateway bindings = mock(UserOAuthBindingGateway.class);
    private final UserGateway users = mock(UserGateway.class);
    private final OAuthRegistrationService registration = mock(OAuthRegistrationService.class);
    private final LoginCredentials credentials =
            LoginCredentials.builder().provider("test").code("code").build();

    private OAuthLoginStrategy strategy(String openId) {
        when(provider.getProviderName()).thenReturn("test");
        when(provider.exchangeToken("code", null)).thenReturn(new OAuthToken("token", null, null, null));
        when(provider.getUserInfo("token"))
                .thenReturn(OAuthUserInfo.builder().openId(openId).build());
        return new OAuthLoginStrategy(
                List.of(provider), bindings, users, registration, mock(UpmsDTOConverter.class), Clock.systemUTC());
    }

    @Test
    void duplicateRegistrationUsesOnlyTheWinningBindingAndRechecksStatus() {
        var strategy = strategy("subject");
        var winner = new UserOAuthBinding();
        winner.setUserId("winner");
        when(bindings.findByProviderAndOpenId("test", "subject"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(registration.register(any(), eq("test"), any())).thenThrow(new DuplicateKeyException("duplicate"));
        var disabled = new User();
        disabled.setStatus((short) 0);
        when(users.findById("winner")).thenReturn(Optional.of(disabled));
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> strategy.authenticate(credentials))
                .satisfies(error ->
                        assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.ACCOUNT_IS_LOCKED_OR_DISABLED));
        verify(bindings, times(2)).findByProviderAndOpenId("test", "subject");
    }

    @Test
    void unrelatedDuplicateDoesNotResolveByContactOrUsername() {
        var strategy = strategy("subject");
        var collision = new DuplicateKeyException("duplicate");
        when(registration.register(any(), eq("test"), any())).thenThrow(collision);
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> strategy.authenticate(credentials))
                .withCause(collision)
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.OPERATION_FAILED));
        verifyNoInteractions(users);
    }

    @Test
    void invalidIdentityDoesNotReachStorage() {
        for (var id : List.of(" ", " padded", "a".repeat(129))) {
            var strategy = strategy(id);
            assertThatExceptionOfType(CommonException.class).isThrownBy(() -> strategy.authenticate(credentials));
        }
        verifyNoInteractions(users, bindings, registration);
    }

    @Test
    void verificationRequiresAnExplicitClaimForTheSameNonblankContact() {
        var profile = OAuthUserInfo.builder()
                .email("one@example.org")
                .emailVerified(true)
                .mobile(" ")
                .mobileVerified(true)
                .build();
        assertThat(profile.isEmailVerified()).isTrue();
        assertThat(profile.isMobileVerified()).isFalse();
        assertThat(OAuthUserInfo.builder()
                        .email("one@example.org")
                        .emailVerified(true)
                        .email("two@example.org")
                        .build()
                        .isEmailVerified())
                .isFalse();
        profile.setEmail("two@example.org");
        assertThat(profile.isEmailVerified()).isFalse();
    }
}
