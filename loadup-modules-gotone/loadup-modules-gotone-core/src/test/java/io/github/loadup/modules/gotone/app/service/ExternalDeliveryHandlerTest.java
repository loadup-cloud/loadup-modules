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
package io.github.loadup.modules.gotone.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider.Outcome;
import io.github.loadup.modules.gotone.app.integration.GotoneProviders;
import io.github.loadup.modules.gotone.app.integration.GotoneSecrets;
import io.github.loadup.modules.gotone.app.port.GotoneConfigurationPort;
import io.github.loadup.modules.gotone.app.port.GotoneConfigurationPort.Binding;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort.Snapshot;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort.Work;
import io.github.loadup.modules.gotone.client.Gotone.Account;
import io.github.loadup.modules.gotone.client.Gotone.Channel;
import io.github.loadup.modules.gotone.client.Gotone.Target;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class ExternalDeliveryHandlerTest {
    private static final String ID = "delivery-1";
    private static final String WORKER = "gotone-test-worker";
    private static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private GotoneDeliveryPort store;
    private GotoneConfigurationPort configuration;
    private GotoneSecrets secrets;
    private TransactionTemplate tx;
    private TaskExecution task;

    @BeforeEach
    void setUp() {
        store = mock(GotoneDeliveryPort.class);
        configuration = mock(GotoneConfigurationPort.class);
        secrets = mock(GotoneSecrets.class);
        when(secrets.resolve(anyString())).thenReturn("secret");
        when(configuration.accounts())
                .thenReturn(List.of(account("sms-a", "env:GOTONE_SECRET_A"), account("sms-b", "env:GOTONE_SECRET_B")));
        when(store.triedAccounts(ID)).thenReturn(Map.of());
        when(store.start(any(), any(), any()))
                .thenAnswer(invocation -> ((Work) invocation.getArgument(0)).attemptNo() + 1);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        tx = new TransactionTemplate(transactions);
        task = mock(TaskExecution.class);
        when(task.bizId()).thenReturn(ID);
        when(task.payload()).thenReturn(ID);
        when(task.attempts()).thenReturn(0);
        when(task.maxAttempts()).thenReturn(3);
        when(task.leaseUntil()).thenReturn(LocalDateTime.now(clock).plusMinutes(1));
    }

    @Test
    void lostClaimCannotMarkAnotherSendUnknown() {
        when(store.lock(ID)).thenReturn(Optional.of(work(1, "SENDING")));
        var worker = handler(executorReturning(new CompletableFuture<>()), Map.of());
        assertThatThrownBy(() -> worker.handle(task, () -> {
                    throw new IllegalStateException("lease lost");
                }))
                .hasMessage("lease lost");
        verify(store, never()).finish(any(), anyInt(), any(), any(), any());
    }

    @Test
    void timeoutLeavesAnotherExecutionsSendingAttemptUntouched() throws Exception {
        // PENDING attempt 0 in this execution, SENDING attempt 1 owned by another execution.
        when(store.lock(ID)).thenReturn(Optional.of(work(0, "PENDING")), Optional.of(work(1, "SENDING")));
        Future<Boolean> future = timedOutFuture(new AtomicReference<>());

        handler(executorReturning(future), Map.of()).handle(task, () -> {});

        verify(store, never()).start(any(), any(), any());
        verify(store, never()).finish(any(), anyInt(), any(), any(), any());
        verify(store, never()).expire(any());
    }

    @Test
    void timeoutMarksOnlyItsOwnSendingAttemptUnknown() throws Exception {
        when(store.lock(ID))
                .thenReturn(
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(1, "SENDING")));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        Future<Boolean> future = timedOutFuture(worker);
        CompletableFuture<Boolean> result = new CompletableFuture<>();

        handler(gatedExecutor(future, entered, worker, result), Map.of("sms-a", () -> {
                    entered.countDown();
                    await(release);
                    return Outcome.unknown("TEST");
                }))
                .handle(task, () -> {});
        release.countDown();
        assertThat(result.get(5, TimeUnit.SECONDS)).isFalse();

        verify(store).start(any(), eq("sms-a"), eq(1));
        verify(store).finish(ID, 1, "UNKNOWN", "DELIVERY_DEADLINE", null);
        verify(store, never()).start(any(), eq("sms-b"), any());
        verify(future).cancel(true);
    }

    @Test
    void timeoutDoesNotRewriteTheSuccessorAttempt() throws Exception {
        when(store.lock(ID))
                .thenReturn(
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(2, "SENDING")));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        Future<Boolean> future = timedOutFuture(worker);
        CompletableFuture<Boolean> result = new CompletableFuture<>();

        handler(gatedExecutor(future, entered, worker, result), Map.of("sms-a", () -> {
                    entered.countDown();
                    await(release);
                    return Outcome.unknown("TEST");
                }))
                .handle(task, () -> {});
        release.countDown();
        assertThat(result.get(5, TimeUnit.SECONDS)).isFalse();

        verify(store, never()).finish(eq(ID), eq(2), anyString(), any(), any());
        verify(store, never()).expire(any());
        verify(store).start(any(), eq("sms-a"), eq(1));
    }

    @Test
    void fallsBackToTheSecondAccountAfterARejection() throws Exception {
        when(store.lock(ID))
                .thenReturn(
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(1, "RETRY_WAIT")));

        handler(
                        directExecutor(),
                        Map.of(
                                "sms-a", () -> Outcome.retry("TRY_NEXT"),
                                "sms-b", () -> Outcome.sent("remote-1")))
                .handle(task, () -> {});

        verify(store).start(any(), eq("sms-a"), eq(1));
        verify(store).start(any(), eq("sms-b"), eq(1));
        verify(store).finish(ID, 1, "RETRY_WAIT", "TRY_NEXT", null);
        verify(store).finish(ID, 2, "SENT", null, "remote-1");
    }

    @Test
    void preparationTimeoutStartsAnAttemptAndDefers() throws Exception {
        when(store.lock(ID)).thenReturn(Optional.of(work(0, "PENDING")), Optional.of(work(0, "PENDING")));
        Future<Boolean> future = timedOutFuture(new AtomicReference<>());

        assertThatThrownBy(() -> handler(executorReturning(future), Map.of()).handle(task, () -> {}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Gotone delivery deferred");

        verify(store).start(any(), isNull(), isNull());
        verify(store).finish(ID, 1, "RETRY_WAIT", "PREPARATION_TIMEOUT", null);
        verify(store, never()).expire(any());
    }

    @Test
    void cancellationCheckedUnderTheRowLockBlocksTheSuccessor() throws Exception {
        Work pending = work(0, "PENDING");
        Work waiting = work(1, "RETRY_WAIT");
        CountDownLatch secondLock = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        AtomicInteger workerLocks = new AtomicInteger();
        when(store.lock(ID)).thenAnswer(invocation -> {
            if (Thread.currentThread().getName().startsWith(WORKER)) {
                if (workerLocks.incrementAndGet() == 1) {
                    return Optional.of(pending);
                }
                secondLock.countDown();
                await(releaseLock);
                return Optional.of(waiting);
            }
            // Both this execution and the timing-out thread observe the same RETRY_WAIT attempt 1.
            return Optional.of(workerLocks.get() == 0 ? pending : waiting);
        });
        AtomicReference<Thread> worker = new AtomicReference<>();
        Future<Boolean> future = timedOutFuture(worker, releaseLock);
        CompletableFuture<Boolean> result = new CompletableFuture<>();

        assertThatThrownBy(() -> handler(
                                gatedExecutor(future, secondLock, worker, result),
                                Map.of(
                                        "sms-a", () -> Outcome.retry("TRY_NEXT"),
                                        "sms-b", () -> Outcome.sent("remote-1")))
                        .handle(task, () -> {}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Gotone delivery deferred");
        assertThat(result.get(5, TimeUnit.SECONDS)).isFalse();

        verify(store).start(any(), eq("sms-a"), eq(1));
        verify(store, never()).start(any(), isNull(), isNull());
        verify(store, never()).start(any(), eq("sms-b"), any());
        verify(store, never()).expire(any());
    }

    @Test
    void timeoutAfterTheSecondAccountStartedMarksOnlyThatAttemptUnknown() throws Exception {
        when(store.lock(ID))
                .thenReturn(
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(1, "RETRY_WAIT")),
                        Optional.of(work(2, "SENDING")));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        Future<Boolean> future = timedOutFuture(worker);
        CompletableFuture<Boolean> result = new CompletableFuture<>();

        handler(
                        gatedExecutor(future, entered, worker, result),
                        Map.of(
                                "sms-a", () -> Outcome.retry("TRY_NEXT"),
                                "sms-b",
                                        () -> {
                                            entered.countDown();
                                            await(release);
                                            return Outcome.unknown("TEST");
                                        }))
                .handle(task, () -> {});
        release.countDown();
        assertThat(result.get(5, TimeUnit.SECONDS)).isFalse();

        verify(store).start(any(), eq("sms-a"), eq(1));
        verify(store).start(any(), eq("sms-b"), eq(1));
        verify(store).finish(ID, 1, "RETRY_WAIT", "TRY_NEXT", null);
        verify(store).finish(ID, 2, "UNKNOWN", "DELIVERY_DEADLINE", null);
        verify(store, never()).finish(eq(ID), eq(1), eq("UNKNOWN"), any(), any());
        verify(store, never()).start(any(), isNull(), isNull());
        verify(store, never()).expire(any());
        verify(future).cancel(true);
    }

    @Test
    void commitFailureLeavesTheReusedSequenceNumberUnclaimed() throws Exception {
        // readWork sees PENDING; the worker starts attempt 1 but its commit fails; another execution then owns attempt
        // 1 as SENDING.
        when(store.lock(ID))
                .thenReturn(
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(0, "PENDING")),
                        Optional.of(work(1, "SENDING")));
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        CountDownLatch commitReached = new CountDownLatch(1);
        AtomicInteger commits = new AtomicInteger();
        doAnswer(invocation -> {
                    if (commits.incrementAndGet() == 2) {
                        commitReached.countDown();
                        throw new IllegalStateException("commit failed");
                    }
                    return null;
                })
                .when(transactions)
                .commit(any());
        tx = new TransactionTemplate(transactions);
        AtomicReference<Thread> worker = new AtomicReference<>();
        Future<Boolean> future = timedOutFuture(worker);
        CompletableFuture<Boolean> result = new CompletableFuture<>();

        handler(gatedExecutor(future, commitReached, worker, result), Map.of()).handle(task, () -> {});

        verify(store, never()).finish(any(), anyInt(), any(), any(), any());
        verify(store, never()).expire(any());
        assertThatThrownBy(() -> result.get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    private SmsDeliveryHandler handler(ExecutorService transport, Map<String, Supplier<Outcome>> outcomes) {
        GotoneProviders providers = new GotoneProviders(List.of(new FakeProvider(outcomes)));
        return new SmsDeliveryHandler(store, configuration, providers, secrets, clock, tx, transport);
    }

    private static Account account(String code, String secretRef) {
        return new Account(code, Channel.SMS, "fake", true, 0, secretRef, 1000, 1000, 1, Map.of());
    }

    private static Work work(int attempt, String status) {
        return new Work(
                ID,
                "map-1",
                Channel.SMS,
                status,
                attempt,
                "sender",
                NOW.plusSeconds(300),
                new Snapshot(Target.address("+8613800000000"), Map.of(), Map.of()));
    }

    private static Future<Boolean> timedOutFuture(AtomicReference<Thread> worker) throws Exception {
        return timedOutFuture(worker, null);
    }

    @SuppressWarnings("unchecked")
    private static Future<Boolean> timedOutFuture(AtomicReference<Thread> worker, CountDownLatch release)
            throws Exception {
        Future<Boolean> future = mock(Future.class);
        when(future.get(anyLong(), any(TimeUnit.class))).thenThrow(new TimeoutException());
        doAnswer(invocation -> {
                    Thread thread = worker.get();
                    if (thread != null) {
                        thread.interrupt();
                    }
                    if (release != null) {
                        release.countDown();
                    }
                    return true;
                })
                .when(future)
                .cancel(true);
        return future;
    }

    private static ExecutorService executorReturning(Future<Boolean> future) {
        ExecutorService transport = mock(ExecutorService.class);
        doReturn(future).when(transport).submit(any(Callable.class));
        return transport;
    }

    private static ExecutorService directExecutor() {
        ExecutorService transport = mock(ExecutorService.class);
        doAnswer(invocation -> {
                    Callable<Boolean> callable = invocation.getArgument(0);
                    return CompletableFuture.completedFuture(callable.call());
                })
                .when(transport)
                .submit(any(Callable.class));
        return transport;
    }

    private static ExecutorService gatedExecutor(
            Future<Boolean> future,
            CountDownLatch gate,
            AtomicReference<Thread> worker,
            CompletableFuture<Boolean> result) {
        ExecutorService transport = mock(ExecutorService.class);
        doAnswer(invocation -> {
                    Callable<Boolean> callable = invocation.getArgument(0);
                    Thread thread = Thread.ofVirtual().name(WORKER).start(() -> {
                        try {
                            result.complete(callable.call());
                        } catch (Throwable failure) {
                            result.completeExceptionally(failure);
                        }
                    });
                    worker.set(thread);
                    if (!gate.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("worker did not reach the gate");
                    }
                    return future;
                })
                .when(transport)
                .submit(any(Callable.class));
        return transport;
    }

    private static void await(CountDownLatch latch) {
        while (true) {
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("worker did not progress within 5s");
                }
                return;
            } catch (InterruptedException ignored) {
                // Clear interruption to emulate a provider or lock wait that outlives cancellation.
            }
        }
    }

    private static final class FakeProvider implements GotoneProvider {
        private final Map<String, Supplier<Outcome>> outcomes;

        FakeProvider(Map<String, Supplier<Outcome>> outcomes) {
            this.outcomes = outcomes;
        }

        @Override
        public String code() {
            return "fake";
        }

        @Override
        public Channel channel() {
            return Channel.SMS;
        }

        @Override
        public Set<String> settings() {
            return Set.of();
        }

        @Override
        public boolean valid(Account account) {
            return true;
        }

        @Override
        public Outcome send(Account account, String secret, Work work, Binding binding) {
            return outcomes.get(account.accountCode()).get();
        }
    }
}
