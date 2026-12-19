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

import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** One Redis hash per destination and purpose. No recipient or plaintext code is sent to Redis. */
public final class RedisVerificationCodeStore implements VerificationCodeStore {
    private static final String RESEND_THRESHOLD =
            Long.toString(TTL.minus(RESEND).toMillis());
    private static final DefaultRedisScript<Long> ISSUE = new DefaultRedisScript<>("""
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl == -1 or ttl > tonumber(ARGV[1]) then return 0 end
            redis.call('HSET', KEYS[1], 'id', ARGV[2], 'value', ARGV[3], 'attempts', 0)
            redis.call('PEXPIRE', KEYS[1], ARGV[4])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> CAN_ISSUE = new DefaultRedisScript<>("""
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl == -1 or ttl > tonumber(ARGV[1]) then return 0 end
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> CONSUME = new DefaultRedisScript<>("""
            if redis.call('PTTL', KEYS[1]) <= 0 then return 0 end
            local value = redis.call('HGET', KEYS[1], 'value')
            if not value then return 0 end
            if value == ARGV[1] then
                if ARGV[2] == '1' then redis.call('HDEL', KEYS[1], 'value')
                else redis.call('DEL', KEYS[1]) end
                return 1
            end
            if redis.call('HINCRBY', KEYS[1], 'attempts', 1) >= tonumber(ARGV[3]) then
                redis.call('HDEL', KEYS[1], 'value')
            end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> DISCARD = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'id') == ARGV[1] then
                return redis.call('HDEL', KEYS[1], 'value')
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final SecretKeySpec secret;

    public RedisVerificationCodeStore(StringRedisTemplate redis, String secret) {
        this.redis = redis;
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || bytes.length < 32) {
            throw new IllegalArgumentException("UPMS verification requires a shared secret of at least 32 bytes");
        }
        this.secret = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Override
    public boolean issue(String key, VerificationCode issuance) {
        String destination = destination(key);
        return execute(
                ISSUE,
                destination,
                RESEND_THRESHOLD,
                issuance.issuanceId(),
                digest(destination + ":" + issuance.code()),
                Long.toString(TTL.toMillis()));
    }

    @Override
    public boolean canIssue(String key) {
        return execute(CAN_ISSUE, destination(key), RESEND_THRESHOLD);
    }

    @Override
    public boolean consume(String key, String code, boolean retainCooldown) {
        String destination = destination(key);
        return execute(
                CONSUME,
                destination,
                digest(destination + ":" + code),
                retainCooldown ? "1" : "0",
                Integer.toString(MAX_ATTEMPTS));
    }

    @Override
    public void discard(String key, String issuanceId) {
        execute(DISCARD, destination(key), issuanceId);
    }

    private boolean execute(DefaultRedisScript<Long> script, String key, Object... arguments) {
        Long result = redis.execute(script, List.of(key), arguments);
        if (result == null) {
            throw new IllegalStateException("Missing Redis verification result");
        }
        return result == 1L;
    }

    private String destination(String key) {
        return "upms:verification:v1:" + digest(key);
    }

    private String digest(String input) {
        try {
            var mac = Mac.getInstance(secret.getAlgorithm());
            mac.init(secret);
            return HexFormat.of().formatHex(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot initialize verification MAC", failure);
        }
    }
}
