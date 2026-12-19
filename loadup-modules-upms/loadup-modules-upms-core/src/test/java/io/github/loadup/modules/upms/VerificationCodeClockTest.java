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

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.modules.upms.app.service.VerificationCodeService;
import io.github.loadup.modules.upms.domain.model.VerificationCode;
import io.github.loadup.modules.upms.infrastructure.repository.LocalVerificationCodeStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class VerificationCodeClockTest {
    @Test
    void enforcesResendAndExpiryWithoutLeakingCodesOrRecipients() {
        var clock = new MutableClock();
        var service = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 100));
        var logger = (Logger) LogUtil.getLogger(VerificationCodeService.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            String email = "private.person@example.test";
            String code = service.generateEmailCode(email);
            assertThat(service.canSendCode(email, "EMAIL")).isFalse();
            clock.now = clock.now.plusSeconds(60);
            assertThat(service.canSendCode(email, "EMAIL")).isTrue();
            clock.now = clock.now.plusSeconds(240);
            assertThat(service.verifyEmailCode(email, code)).isFalse();
            String sms = service.generateSmsCode("13812345678");
            assertThat(service.verifySmsCode("13812345678", sms)).isTrue();
            assertThat(service.verifySmsCode("13812345678", sms)).isFalse();
            for (var event : appender.list) {
                assertThat(event.getFormattedMessage()).doesNotContain(code, sms, email, "13812345678");
                assertThat(event.getThrowableProxy()).isNull();
            }
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void concurrentLoginAttemptsConsumeTheSameCodeOnlyOnce() throws Exception {
        var clock = new MutableClock();
        var service = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 100));
        String email = "account@example.test";
        String code = service.generateEmailCode(email);
        int callers = 8;
        var start = new CyclicBarrier(callers);
        var results = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (int i = 0; i < callers; i++) {
                results.add(executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return service.verifyEmailCode(email, code);
                }));
            }
            int successes = 0;
            for (var result : results) {
                if (result.get(10, TimeUnit.SECONDS)) {
                    successes++;
                }
            }
            assertThat(successes).isEqualTo(1);
        }
    }

    @Test
    void fifthAttemptMaySucceedButFiveFailuresInvalidateTheCode() {
        var clock = new MutableClock();
        var service = new VerificationCodeService(clock, new LocalVerificationCodeStore(clock, 100));
        String mobile = "13812345678";
        String code = service.generateSmsCode(mobile);
        for (int i = 0; i < 4; i++) {
            assertThat(service.verifySmsCode(mobile, "invalid")).isFalse();
        }
        assertThat(service.verifySmsCode(mobile, code)).isTrue();
        String replacement = service.generateSmsCode(mobile);
        for (int i = 0; i < 5; i++) {
            assertThat(service.verifySmsCode(mobile, "invalid")).isFalse();
        }
        assertThat(service.verifySmsCode(mobile, replacement)).isFalse();
    }

    @Test
    void expiredEntriesFreeCapacityWithoutRevisitingTheOriginalDestination() {
        var clock = new MutableClock();
        var store = new LocalVerificationCodeStore(clock, 1);
        var first = new VerificationCode("first", "123456", clock.instant());
        assertThat(store.issue("a", first)).isTrue();
        assertThat(store.canIssue("b")).isFalse();
        assertThat(store.issue("b", first)).isFalse();
        clock.now = clock.now.plusSeconds(299);
        assertThat(store.consume("a", "wrong", true)).isFalse();
        clock.now = clock.now.plusSeconds(1);
        assertThat(store.canIssue("b")).isTrue();
        assertThat(store.issue("b", new VerificationCode("second", "654321", clock.instant())))
                .isTrue();
        assertThat(store.consume("a", first.code(), true)).isFalse();
    }

    @Test
    void lateFailureDoesNotDiscardReplacementEvenWithIdenticalDigits() {
        var clock = new MutableClock();
        var store = new LocalVerificationCodeStore(clock, 10);
        assertThat(store.issue("a", new VerificationCode("old", "123456", clock.instant())))
                .isTrue();
        clock.now = clock.now.plusSeconds(60);
        assertThat(store.issue("a", new VerificationCode("new", "123456", clock.instant())))
                .isTrue();
        store.discard("a", "old");
        assertThat(store.consume("a", "123456", true)).isTrue();
        assertThat(store.canIssue("a")).isFalse();
        assertThat(store.consume("a", "123456", true)).isFalse();
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-11T00:00:00Z");

        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }
}
