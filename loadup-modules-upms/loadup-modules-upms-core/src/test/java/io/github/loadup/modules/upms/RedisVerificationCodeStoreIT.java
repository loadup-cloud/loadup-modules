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

import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import io.github.loadup.modules.upms.infrastructure.repository.RedisVerificationCodeStore;
import io.github.loadup.testify.starter.TestifyTest;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@TestifyTest(classes = TestApplication.class)
@EnableTestContainers(
        value = {ContainerType.POSTGRESQL, ContainerType.REDIS},
        reuse = false)
class RedisVerificationCodeStoreIT {
    private static final String SECRET = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("loadup.modules.upms.verification.store", () -> "redis");
        registry.add("loadup.modules.upms.verification.redis-secret", () -> SECRET);
    }

    @Test
    void replicasShareIssuanceConsumptionAndCooldown(
            @Autowired VerificationCodeStore first, @Autowired StringRedisTemplate redis) throws Exception {
        assertThat(first).isInstanceOf(RedisVerificationCodeStore.class);
        var second = new RedisVerificationCodeStore(redis, SECRET);
        String key = UUID.randomUUID().toString();
        var issuance = new VerificationCode("first", "123456", Instant.now());
        assertThat(first.issue(key, issuance)).isTrue();
        assertThat(second.canIssue(key)).isFalse();
        assertThat(second.issue(key, issuance)).isFalse();
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return first.consume(key, issuance.code(), true);
            });
            var right = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return second.consume(key, issuance.code(), true);
            });
            assertThat(left.get(10, TimeUnit.SECONDS)).isNotEqualTo(right.get(10, TimeUnit.SECONDS));
        }
        assertThat(second.canIssue(key)).isFalse();
        assertThat(first.consume(key, issuance.code(), true)).isFalse();
    }

    @Test
    void replicasShareAttemptLimitAndDiscardOnlyMatchingIssuance(
            @Autowired VerificationCodeStore first, @Autowired StringRedisTemplate redis) {
        var second = new RedisVerificationCodeStore(redis, SECRET);
        String key = UUID.randomUUID().toString();
        var issuance = new VerificationCode("current", "123456", Instant.now());
        assertThat(first.issue(key, issuance)).isTrue();
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(second.consume(key, "wrong", false)).isFalse();
        }
        assertThat(first.consume(key, issuance.code(), false)).isFalse();
        String other = UUID.randomUUID().toString();
        assertThat(second.issue(other, issuance)).isTrue();
        first.discard(other, "previous");
        assertThat(second.consume(other, issuance.code(), false)).isTrue();
        assertThat(first.issue(other, issuance)).isTrue();
        second.discard(other, issuance.issuanceId());
        assertThat(first.consume(other, issuance.code(), true)).isFalse();
    }
}
