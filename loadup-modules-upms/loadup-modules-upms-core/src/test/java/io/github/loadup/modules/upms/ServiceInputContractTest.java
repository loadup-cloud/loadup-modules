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
package io.github.loadup.modules.upms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.autoconfigure.RegistrationProperties;
import io.github.loadup.modules.upms.app.autoconfigure.UpmsSecurityProperties;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.security.PasswordPolicySettings;
import io.github.loadup.modules.upms.app.service.AuthenticationService;
import io.github.loadup.modules.upms.app.service.PasswordResetService;
import io.github.loadup.modules.upms.app.service.RegistrationPolicy;
import io.github.loadup.modules.upms.app.service.UserProvisioning;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.app.service.VerificationCodeService;
import io.github.loadup.modules.upms.app.strategy.LoginStrategyManager;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.command.UserPasswordChangeCommand;
import io.github.loadup.modules.upms.client.command.UserPasswordResetCommand;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.query.UserPageQuery;
import io.github.loadup.modules.upms.client.validation.PasswordPolicy;
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.LoginLogGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.infrastructure.repository.LocalVerificationCodeStore;
import jakarta.validation.Validator;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.security.crypto.password.PasswordEncoder;

class ServiceInputContractTest {
    private final UserGateway users = mock(UserGateway.class);
    private final RoleGateway roles = mock(RoleGateway.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);

    private UserService service() {
        return service(new PasswordPolicySettings(new UpmsSecurityProperties()));
    }

    private UserService service(PasswordPolicySettings policy) {
        var departments = mock(DepartmentGateway.class);
        return new UserService(
                users,
                roles,
                departments,
                passwords,
                mock(UpmsDTOConverter.class),
                Clock.systemUTC(),
                policy,
                new UserProvisioning(users, roles, departments, passwords));
    }

    @Test
    void creatingAnAccountCannotFabricateATemporaryLock() {
        var create = new UserCreateCommand();
        create.setStatus((short) 2);
        create.setPassword("Valid12345");
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> service().createUser(create))
                .satisfies(
                        error -> assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.INVALID_USER_STATUS));
        verifyNoInteractions(users, passwords);
    }

    @ParameterizedTest
    @EnumSource(PasswordPolicy.class)
    void allPasswordWriteEntryPointsRejectInvalidInputBeforeSideEffects(PasswordPolicy strength) {
        var properties = new UpmsSecurityProperties();
        properties.setPasswordStrength(strength);
        var policy = new PasswordPolicySettings(properties);
        var value = strength == PasswordPolicy.NORMAL ? "short" : "normal-only-password";
        var code = strength == PasswordPolicy.NORMAL
                ? UpmsResultCodeEnum.INVALID_PASSWORD
                : UpmsResultCodeEnum.PASSWORD_STRENGTH_REQUIRED;
        var service = service(policy);
        var create = new UserCreateCommand();
        create.setPassword(value);
        var change = new UserPasswordChangeCommand(null, "old", value, value);
        var reset = new UserPasswordResetCommand(null, null, value, null, null);
        var register = new UserRegisterCommand("new_user", value, null, null, null);
        var codes = mock(VerificationCodeService.class);
        var resetService =
                new PasswordResetService(users, codes, passwords, policy, Optional.empty(), Optional.empty());
        var auth = new AuthenticationService(
                users,
                mock(LoginLogGateway.class),
                new RegistrationPolicy(new RegistrationProperties(true, "dept", null), roles),
                new DefaultListableBeanFactory().getBeanProvider(Validator.class),
                mock(LoginStrategyManager.class),
                service,
                mock(UpmsDTOConverter.class),
                Clock.systemUTC(),
                policy);
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> service.createUser(create))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(code));
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> service.changePassword(change))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(code));
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> resetService.resetPassword(reset))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(code));
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> auth.register(register))
                .satisfies(error -> assertThat(error.getResultCode()).isEqualTo(code));
        verifyNoInteractions(users, roles, passwords, codes);
    }

    @Test
    void onlyDeliversToVerifiedEmailsAndConsumesResetCodesSeparatelyFromLoginCodes() {
        var clock = Clock.systemUTC();
        var verification = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 100));
        var sentCode = new AtomicReference<String>();
        var service = new PasswordResetService(
                users,
                verification,
                passwords,
                () -> PasswordPolicy.NORMAL,
                Optional.of((email, code) -> sentCode.set(code)),
                Optional.empty());
        var user = new User();
        user.setId("user-id");
        user.setStatus((short) 1);
        user.setPassword("old-hash");
        user.setEmail("account@example.test");
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.findByUsername("account")).thenReturn(Optional.of(user));

        service.sendEmailVerificationCode(user.getEmail());
        assertThat(sentCode.get()).isNull();

        user.setEmailVerified(true);
        var original = new UserPasswordResetCommand(
                "account",
                verification.generateEmailCode(user.getEmail()),
                "a-new-password",
                "a-new-password",
                "EMAIL");
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.resetPassword(original));
        verify(users, never()).resetPasswordWithVerifiedEmail(any(), any(), any(), any());

        service.sendEmailVerificationCode(user.getEmail());
        assertThat(sentCode.get()).matches("[0-9]{6}");
        assertThat(verification.verifyEmailCode(user.getEmail(), original.verificationCode()))
                .isTrue();
        var command = new UserPasswordResetCommand(
                original.username(),
                sentCode.get(),
                original.newPassword(),
                original.confirmPassword(),
                original.verificationType());
        when(passwords.encode(command.newPassword())).thenReturn("new-hash");
        when(users.resetPasswordWithVerifiedEmail(user.getId(), user.getEmail(), "old-hash", "new-hash"))
                .thenReturn(true);

        service.resetPassword(command);
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.resetPassword(command));
        verify(users).resetPasswordWithVerifiedEmail(user.getId(), user.getEmail(), "old-hash", "new-hash");
    }

    @Test
    void smsResetRequiresSenderAndVerifiedMobileAndUsesConditionalPasswordUpdate() {
        var clock = Clock.systemUTC();
        var codes = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 10));
        var missing = new PasswordResetService(
                users, codes, passwords, () -> PasswordPolicy.NORMAL, Optional.empty(), Optional.empty());
        String mobile = "13812345678";
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> missing.sendSmsVerificationCode(mobile))
                .satisfies(error ->
                        assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.PASSWORD_RESET_UNAVAILABLE));
        verifyNoInteractions(users);
        var sent = new AtomicReference<String>();
        var service = new PasswordResetService(
                users, codes, passwords, () -> PasswordPolicy.NORMAL, Optional.empty(), Optional.of((target, code) -> {
                    assertThat(target).isEqualTo(mobile);
                    sent.set(code);
                }));
        var user = new User();
        user.setId("user-id");
        user.setStatus((short) 1);
        user.setPassword("old-hash");
        user.setMobile(mobile);
        when(users.findByMobile(mobile)).thenReturn(Optional.of(user));
        when(users.findByUsername("account")).thenReturn(Optional.of(user));
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.sendSmsVerificationCode(mobile));
        assertThat(sent.get()).isNull();
        user.setMobileVerified(true);
        service.sendSmsVerificationCode(mobile);
        assertThat(sent.get()).matches("[0-9]{6}");
        assertThat(codes.verifySmsCode(mobile, sent.get())).isFalse();
        var command = new UserPasswordResetCommand("account", sent.get(), "a-new-password", "a-new-password", "SMS");
        when(passwords.encode(command.newPassword())).thenReturn("new-hash");
        when(users.resetPasswordWithVerifiedMobile(user.getId(), mobile, "old-hash", "new-hash"))
                .thenReturn(true);
        service.resetPassword(command);
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.resetPassword(command));
        verify(users).resetPasswordWithVerifiedMobile(user.getId(), mobile, "old-hash", "new-hash");
        verify(users, never()).updateProfile(any());
    }

    @Test
    void failedSmsDeliveryInvalidatesTheCodeAndKeepsTheCooldown() {
        var clock = Clock.systemUTC();
        var codes = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 10));
        var attempted = new AtomicReference<String>();
        var service = new PasswordResetService(
                users, codes, passwords, () -> PasswordPolicy.NORMAL, Optional.empty(), Optional.of((target, code) -> {
                    attempted.set(code);
                    throw new IllegalStateException("delivery failed");
                }));
        var user = new User();
        user.setId("user-id");
        user.setMobile("13812345678");
        user.setStatus((short) 1);
        user.setMobileVerified(true);
        when(users.findByMobile(user.getMobile())).thenReturn(Optional.of(user));
        when(users.findByUsername("account")).thenReturn(Optional.of(user));
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> service.sendSmsVerificationCode(user.getMobile()))
                .satisfies(error ->
                        assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.PASSWORD_RESET_UNAVAILABLE));
        assertThat(attempted.get()).isNotNull();
        var command =
                new UserPasswordResetCommand("account", attempted.get(), "a-new-password", "a-new-password", "SMS");
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.resetPassword(command));
        verifyNoInteractions(passwords);
        assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> service.sendSmsVerificationCode(user.getMobile()))
                .satisfies(error -> assertThat(error.getResultCode())
                        .isEqualTo(UpmsResultCodeEnum.VERIFICATION_REQUESTS_ARE_RATE_LIMITED));
    }

    @Test
    void hidesContactAndKeywordFiltersFromDiagnostics() {
        var query = UserPageQuery.builder()
                .keyword("ExampleName")
                .realName("FullName")
                .mobile("13800000001")
                .email("example@example.org")
                .build();
        assertThat(query.toString()).doesNotContain(query.keyword(), query.realName(), query.email(), query.mobile());
    }

    @Test
    void defaultsPaginationAndPassesWhitelistedSortToPersistencePort() {
        var service = service();
        var query = UserPageQuery.builder();
        query.page(null);
        query.size(null);
        query.sortBy("username");
        query.sortOrder("ASC");
        when(users.search(any(), any())).thenReturn(PageResult.of(List.of(), 0, 1, 20));
        var page = service.queryUsers(query.build());
        assertThat(page.getPageInfo().pageIndex()).isEqualTo(1);
        assertThat(page.getPageInfo().pageSize()).isEqualTo(20);
        verify(users)
                .search(
                        argThat(p -> p.pageNum() == 1 && p.pageSize() == 20),
                        argThat(filter -> filter.sort() == UserGateway.SortField.USERNAME && !filter.descending()));
        verifyNoInteractions(roles);
        clearInvocations(users);
        query.sortBy("id DESC; DROP TABLE users");
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.queryUsers(query.build()));
        query.sortBy("id");
        query.sortOrder("sideways");
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.queryUsers(query.build()));
        query.sortOrder("DESC");
        query.status((short) 3);
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.queryUsers(query.build()));
        query.status(null);
        query.size(101);
        assertThatExceptionOfType(CommonException.class).isThrownBy(() -> service.queryUsers(query.build()));
        verifyNoInteractions(users);
    }
}
