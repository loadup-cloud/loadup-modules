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
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Issues and verifies one-time email and SMS verification codes. */
@Service
public class VerificationCodeService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Clock clock;
    private final VerificationCodeStore store;

    public VerificationCodeService(Clock clock, VerificationCodeStore store) {
        this.clock = clock;
        this.store = store;
    }

    public String generateCode(String target, String type) {
        return issue(loginKey(target, type))
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.VERIFICATION_REQUESTS_ARE_RATE_LIMITED))
                .code();
    }

    private Optional<VerificationCode> issue(String key) {
        var digits = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            digits.append(RANDOM.nextInt(10));
        }
        var issuance = new VerificationCode(UUID.randomUUID().toString(), digits.toString(), clock.instant());
        return store.issue(key, issuance) ? Optional.of(issuance) : Optional.empty();
    }

    Optional<VerificationCode> issueResetCode(String userId, String target, String type) {
        return issue(resetKey(userId, target, type));
    }

    boolean consumeResetCode(String userId, String target, String type, String code) {
        return store.consume(resetKey(userId, target, type), code, true);
    }

    void discardResetCode(String userId, String target, String type, String issuanceId) {
        store.discard(resetKey(userId, target, type), issuanceId);
    }

    private static String resetKey(String userId, String target, String type) {
        return "reset:" + type + ":" + userId.length() + ":" + userId + ":" + target;
    }

    private static String loginKey(String target, String type) {
        return "login:" + type.length() + ":" + type + ":" + target;
    }

    public boolean validateCode(String target, String type, String code) {
        return store.consume(loginKey(target, type), code, false);
    }

    public boolean canSendCode(String target, String type) {
        return store.canIssue(loginKey(target, type));
    }

    public boolean verifySmsCode(String mobile, String code) {
        return validateCode(mobile, "SMS", code);
    }

    public boolean verifyEmailCode(String email, String code) {
        return validateCode(email, "EMAIL", code);
    }

    public String generateSmsCode(String mobile) {
        return generateCode(mobile, "SMS");
    }

    public String generateEmailCode(String email) {
        return generateCode(email, "EMAIL");
    }
}
