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
package io.github.loadup.modules.upms.infrastructure.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/** Bounded, single-instance storage. Reads and failed attempts never extend the original TTL. */
public final class LocalVerificationCodeStore implements VerificationCodeStore {
    private final Clock clock;
    private final int capacity;
    private final Cache<String, Entry> entries;

    public LocalVerificationCodeStore(Clock clock, int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("Verification code capacity must be positive");
        }
        this.clock = clock;
        this.capacity = capacity;
        entries = Caffeine.newBuilder()
                .maximumSize(capacity)
                .expireAfterWrite(TTL)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(clock.millis()))
                .scheduler(Scheduler.systemScheduler())
                .build();
    }

    @Override
    public synchronized boolean issue(String key, VerificationCode issuance) {
        if (!canIssue(key)) {
            return false;
        }
        entries.put(key, new Entry(issuance));
        return true;
    }

    @Override
    public synchronized boolean canIssue(String key) {
        var entry = entries.getIfPresent(key);
        if (entry != null) {
            return !clock.instant().isBefore(entry.createdAt.plus(RESEND));
        }
        if (entries.estimatedSize() >= capacity) {
            entries.cleanUp();
        }
        return entries.estimatedSize() < capacity;
    }

    @Override
    public synchronized boolean consume(String key, String code, boolean retainCooldown) {
        var entry = entries.getIfPresent(key);
        if (entry == null || entry.code == null || !clock.instant().isBefore(entry.createdAt.plus(TTL))) {
            return false;
        }
        boolean matches = entry.code.equals(code);
        entry.attempts++;
        if (matches && !retainCooldown) {
            entries.invalidate(key);
        } else if (matches || entry.attempts >= MAX_ATTEMPTS) {
            entry.code = null;
        }
        return matches;
    }

    @Override
    public synchronized void discard(String key, String issuanceId) {
        var entry = entries.getIfPresent(key);
        if (entry != null && entry.id.equals(issuanceId)) {
            entry.code = null;
        }
    }

    private static final class Entry {
        private final String id;
        private final Instant createdAt;
        private String code;
        private int attempts;

        private Entry(VerificationCode issuance) {
            id = issuance.issuanceId();
            createdAt = issuance.createdAt();
            code = issuance.code();
        }
    }
}
