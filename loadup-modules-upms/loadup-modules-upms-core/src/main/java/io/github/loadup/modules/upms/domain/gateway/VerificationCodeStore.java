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
package io.github.loadup.modules.upms.domain.gateway;

import io.github.loadup.modules.upms.domain.model.VerificationCode;
import java.time.Duration;

/** Atomic operations scoped to a single login or recovery destination. */
public interface VerificationCodeStore {
    Duration TTL = Duration.ofMinutes(5);
    Duration RESEND = Duration.ofMinutes(1);
    int MAX_ATTEMPTS = 5;

    boolean issue(String key, VerificationCode issuance);

    boolean canIssue(String key);

    boolean consume(String key, String code, boolean retainCooldown);

    void discard(String key, String issuanceId);
}
