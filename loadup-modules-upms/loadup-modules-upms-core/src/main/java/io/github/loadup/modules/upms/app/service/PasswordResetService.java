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

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.modules.upms.client.command.UserPasswordResetCommand;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.PasswordPolicyFacade;
import io.github.loadup.modules.upms.client.facade.PasswordResetFacade;
import io.github.loadup.modules.upms.client.spi.PasswordResetEmailSender;
import io.github.loadup.modules.upms.client.spi.PasswordResetSmsSender;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Password reset facade that sends verification codes and resets credentials. */
@Service
public class PasswordResetService implements PasswordResetFacade {
    private static final String EMAIL = "EMAIL";
    private static final String SMS = "SMS";

    private final UserGateway userGateway;
    private final VerificationCodeService verificationCodeService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyFacade passwordPolicies;
    private final Optional<PasswordResetEmailSender> emailSender;
    private final Optional<PasswordResetSmsSender> smsSender;

    public PasswordResetService(
            UserGateway userGateway,
            VerificationCodeService verificationCodeService,
            PasswordEncoder passwordEncoder,
            PasswordPolicyFacade passwordPolicies,
            Optional<PasswordResetEmailSender> emailSender,
            Optional<PasswordResetSmsSender> smsSender) {
        this.smsSender = smsSender;
        this.userGateway = userGateway;
        this.verificationCodeService = verificationCodeService;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicies = passwordPolicies;
        this.emailSender = emailSender;
    }

    @Override
    public void sendEmailVerificationCode(String email) {
        var sender = emailSender.orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PASSWORD_RESET_UNAVAILABLE));
        userGateway
                .findByEmail(email)
                .filter(User::isEnabled)
                .filter(user -> Boolean.TRUE.equals(user.getEmailVerified()))
                .ifPresent(user -> verificationCodeService
                        .issueResetCode(user.getId(), user.getEmail(), EMAIL)
                        .ifPresent(code -> sendEmailCode(sender, user, code)));
    }

    private void sendEmailCode(PasswordResetEmailSender sender, User user, VerificationCode code) {
        try {
            sender.send(user.getEmail(), code.code());
        } catch (RuntimeException failure) {
            verificationCodeService.discardResetCode(user.getId(), user.getEmail(), EMAIL, code.issuanceId());
            LogUtil.warn(
                    PasswordResetService.class,
                    "Password reset email could not be delivered ({})",
                    failure.getClass().getSimpleName());
        }
    }

    @Override
    public void sendSmsVerificationCode(String mobile) {
        var sender = smsSender.orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PASSWORD_RESET_UNAVAILABLE));
        var user = userGateway
                .findByMobile(mobile)
                .filter(User::isEnabled)
                .filter(account -> Boolean.TRUE.equals(account.getMobileVerified()))
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.PHONE_NUMBER_IS_NOT_REGISTERED));
        String target = user.getMobile();
        var issuance = verificationCodeService
                .issueResetCode(user.getId(), target, SMS)
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.VERIFICATION_REQUESTS_ARE_RATE_LIMITED));
        try {
            sender.send(target, issuance.code());
        } catch (RuntimeException failure) {
            verificationCodeService.discardResetCode(user.getId(), target, SMS, issuance.issuanceId());
            LogUtil.warn(
                    PasswordResetService.class,
                    "Password reset SMS could not be delivered ({})",
                    failure.getClass().getSimpleName());
            throw new CommonException(UpmsResultCodeEnum.PASSWORD_RESET_UNAVAILABLE, failure);
        }
    }

    /** Reset password with verification code */
    @Transactional
    public void resetPassword(UserPasswordResetCommand command) {
        if (command == null) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        passwordPolicies.currentPolicy().requireValid(command.getNewPassword());
        // Check new password confirmation
        if (!command.getNewPassword().equals(command.getConfirmPassword())) {
            throw new CommonException(UpmsResultCodeEnum.PASSWORD_CONFIRMATION_DOES_NOT_MATCH);
        }

        boolean email = EMAIL.equalsIgnoreCase(command.getVerificationType());
        if (!email && !SMS.equalsIgnoreCase(command.getVerificationType())) {
            throw new CommonException(UpmsResultCodeEnum.UNSUPPORTED_VERIFICATION_METHOD);
        }
        User user = userGateway
                .findByUsername(command.getUsername())
                .filter(User::isEnabled)
                .orElseThrow(PasswordResetService::invalidCode);
        String target = email ? user.getEmail() : user.getMobile();
        if (target == null
                || !Boolean.TRUE.equals(email ? user.getEmailVerified() : user.getMobileVerified())
                || !verificationCodeService.consumeResetCode(
                        user.getId(), target, email ? EMAIL : SMS, command.getVerificationCode())) {
            throw invalidCode();
        }

        String hash = passwordEncoder.encode(command.getNewPassword());
        boolean updated = email
                ? userGateway.resetPasswordWithVerifiedEmail(user.getId(), target, user.getPassword(), hash)
                : userGateway.resetPasswordWithVerifiedMobile(user.getId(), target, user.getPassword(), hash);
        if (!updated) {
            throw invalidCode();
        }
    }

    private static CommonException invalidCode() {
        return new CommonException(UpmsResultCodeEnum.VERIFICATION_CODE_IS_INVALID_OR_EXPIRED);
    }
}
