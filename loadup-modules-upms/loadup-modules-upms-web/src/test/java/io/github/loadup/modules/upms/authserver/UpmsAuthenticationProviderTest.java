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
package io.github.loadup.modules.upms.authserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.loadup.modules.upms.app.service.LoginAuthorizationService;
import io.github.loadup.modules.upms.client.command.UserLoginCommand;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.facade.AuthenticationFacade;
import io.github.loadup.modules.upms.domain.service.UserPermissionService;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class UpmsAuthenticationProviderTest {
    @Test
    void refusesAnAccountThatBecameInactiveDuringLogin() {
        var authentication = mock(AuthenticationFacade.class);
        when(authentication.login(any()))
                .thenReturn(AuthenticatedUserDTO.builder().userId("locked").build());
        var authorization = mock(LoginAuthorizationService.class);
        var provider = new UpmsAuthenticationProvider(authentication, authorization);
        Assertions.assertThatThrownBy(
                        () -> provider.authenticate(new UsernamePasswordAuthenticationToken("ada", "secret")))
                .isInstanceOf(BadCredentialsException.class);
        verify(authorization).load("locked");
    }

    @Test
    void delegatesCredentialsAndReturnsUserIdAndAuthorities() {
        AuthenticationFacade authenticationService = mock(AuthenticationFacade.class);
        var authorization = mock(LoginAuthorizationService.class);
        when(authenticationService.login(any(UserLoginCommand.class)))
                .thenReturn(AuthenticatedUserDTO.builder()
                        .userId("u-1")
                        .username("ada")
                        .build());
        when(authorization.load("u-1"))
                .thenReturn(Optional.of(new UserPermissionService.Authorities(Set.of("ADMIN"), Set.of("user:write"))));

        var provider = new UpmsAuthenticationProvider(authenticationService, authorization);
        var result = provider.authenticate(new UsernamePasswordAuthenticationToken("ada", "secret"));

        ArgumentCaptor<UserLoginCommand> command = ArgumentCaptor.forClass(UserLoginCommand.class);
        verify(authenticationService).login(command.capture());
        assertThat(command.getValue().getUsername()).isEqualTo("ada");
        assertThat(command.getValue().getPassword()).isEqualTo("secret");
        assertThat(((UpmsPrincipal) result.getPrincipal()).subjectId()).isEqualTo("u-1");
        assertThat(result.getAuthorities()).extracting("authority").contains("ROLE_ADMIN", "user:write");
    }
}
