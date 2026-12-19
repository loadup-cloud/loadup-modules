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
package io.github.loadup.modules.upms.infrastructure.autoconfigure;

import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.infrastructure.repository.RedisVerificationCodeStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Redis is opt-in. Missing infrastructure must never switch a replica to local verification. */
@AutoConfiguration
@ConditionalOnClass(StringRedisTemplate.class)
@ConditionalOnProperty(prefix = "loadup.modules.upms.verification", name = "store", havingValue = "redis")
public class UpmsRedisVerificationAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(VerificationCodeStore.class)
    public VerificationCodeStore redisVerificationCodeStore(
            StringRedisTemplate redis, @Value("${loadup.modules.upms.verification.redis-secret:}") String secret) {
        return new RedisVerificationCodeStore(redis, secret);
    }
}
