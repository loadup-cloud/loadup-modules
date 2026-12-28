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

import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskLeaseGuard;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider.Outcome;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider.Result;
import io.github.loadup.modules.gotone.app.integration.GotoneProviders;
import io.github.loadup.modules.gotone.app.integration.GotoneSecrets;
import io.github.loadup.modules.gotone.app.port.GotoneConfigurationPort;
import io.github.loadup.modules.gotone.app.port.GotoneConfigurationPort.Binding;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort.Work;
import io.github.loadup.modules.gotone.client.Gotone.Account;
import io.github.loadup.modules.gotone.client.Gotone.Channel;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.transaction.support.TransactionTemplate;

abstract class ExternalDeliveryHandler extends GotoneDeliveryHandler {
    protected final GotoneSecrets secrets;
    private final GotoneConfigurationPort configuration;
    private final GotoneProviders providers;
    private final ExecutorService transport;
    private final Semaphore capacity = new Semaphore(4);

    ExternalDeliveryHandler(
            Channel channel,
            GotoneDeliveryPort store,
            GotoneConfigurationPort configuration,
            GotoneProviders providers,
            GotoneSecrets secrets,
            Clock clock,
            TransactionTemplate tx,
            ExecutorService transport) {
        super(channel, store, clock, tx);
        this.configuration = configuration;
        this.providers = providers;
        this.secrets = secrets;
        this.transport = transport;
    }

    private static void retryTask() {
        throw new IllegalStateException("Gotone delivery deferred");
    }

    @Override
    protected final void deliver(String id, TaskExecution task, TaskLeaseGuard guard) {
        Work work = tx.execute(status -> readWork(id, guard));
        if (work == null) {
            return;
        }
        Attempts attempts = new Attempts(guard);
        Future<Boolean> future = transport.submit(() -> {
            if (!capacity.tryAcquire()) {
                return recordDeferred(work, task, "CHANNEL_BUSY", attempts);
            }
            try {
                return sendExternal(work, task, attempts);
            } finally {
                capacity.release();
            }
        });
        long leaseMillis = task.leaseUntil() == null
                ? 65000
                : Duration.between(LocalDateTime.now(clock), task.leaseUntil()).toMillis() - 1000;
        long deliveryMillis =
                Duration.between(clock.instant(), work.expiresAt()).toMillis();
        long waitMillis = Math.max(1, Math.min(Math.min(65000, leaseMillis), deliveryMillis));
        try {
            if (future.get(waitMillis, TimeUnit.MILLISECONDS)) {
                retryTask();
            }
        } catch (TimeoutException exception) {
            attempts.cancel();
            future.cancel(true);
            timeout(work, task, attempts);
        } catch (InterruptedException exception) {
            attempts.cancel();
            future.cancel(true);
            try {
                timeout(work, task, attempts);
            } finally {
                Thread.currentThread().interrupt();
            }
        } catch (ExecutionException exception) {
            // Do not include adapter exception messages in the task log.
            throw new IllegalStateException("Gotone worker failed");
        }
    }

    protected boolean acceptsAccount(Work work, Account account) {
        return true;
    }

    protected Account resolveDestination(Account account) {
        return account;
    }

    private boolean sendExternal(Work original, TaskExecution task, Attempts attempts) {
        List<Candidate> candidates = candidates(original);
        boolean fallback = original.channel() == Channel.SMS || original.channel() == Channel.EMAIL;
        if (original.channel() == Channel.PUSH && candidates.size() > 1) {
            return recordDeferred(original, task, "PUSH_ACCOUNT_AMBIGUOUS", attempts);
        }
        int attemptNo = original.attemptNo();
        String expectedStatus = original.status();
        boolean retryable = false;
        for (Candidate candidate : candidates) {
            if (attempts.cancelled() || Thread.currentThread().isInterrupted()) {
                return true;
            }
            Account account = candidate.account();
            String secret;
            try {
                secret = secrets.resolve(account.secretRef());
                if (account.secretRef() != null && (secret == null || secret.isBlank())) {
                    continue;
                }
                account = resolveDestination(account);
                if (account == null) {
                    continue;
                }
            } catch (RuntimeException exception) {
                continue;
            }
            if (attempts.cancelled() || Thread.currentThread().isInterrupted()) {
                return true;
            }
            Account selected = account;
            int expectedAttempt = attemptNo;
            String expectedState = expectedStatus;
            Pending pending = attempts.start(() -> tx.execute(status -> {
                Work latest = store.lock(original.id()).orElseThrow();
                attempts.guard.lock();
                if (attempts.cancelled()
                        || Thread.currentThread().isInterrupted()
                        || latest.attemptNo() != expectedAttempt
                        || !latest.status().equals(expectedState)) {
                    return null;
                }
                if (!clock.instant().isBefore(latest.expiresAt())) {
                    store.expire(original.id());
                    return null;
                }
                int attempt = store.start(latest, selected.accountCode(), selected.version());
                return new Pending(latest, attempt);
            }));
            if (pending == null) {
                return false;
            }
            if (attempts.cancelled() || Thread.currentThread().isInterrupted()) {
                return true;
            }
            Outcome outcome;
            try {
                outcome = candidate.provider().send(selected, secret, pending.work(), candidate.binding());
            } catch (RuntimeException exception) {
                outcome = Outcome.unknown("ADAPTER_FAILED_WITHOUT_RESULT");
            }
            if (!fallback || outcome.result() == Result.SENT || outcome.result() == Result.UNKNOWN) {
                return finish(original.id(), pending.attempt(), outcome, task);
            }
            // Keep each provider's outcome and leave the delivery open for the next account.
            Outcome rejection = outcome;
            tx.executeWithoutResult(status -> recordOutcome(original.id(), pending.attempt(), "RETRY_WAIT", rejection));
            attemptNo = pending.attempt();
            expectedStatus = "RETRY_WAIT";
            retryable |= outcome.result() == Result.RETRY_WAIT;
        }
        if (attemptNo == original.attemptNo()) {
            return recordDeferred(original, task, "NO_AVAILABLE_ACCOUNT", attempts);
        }
        if (retryable && task.attempts() < task.maxAttempts()) {
            return true;
        }
        int lastAttempt = attemptNo;
        tx.executeWithoutResult(status -> store.failWaiting(original.id(), lastAttempt));
        return false;
    }

    private List<Candidate> candidates(Work work) {
        var tried = store.triedAccounts(work.id());
        return configuration.accounts().stream()
                .filter(account -> account.enabled() && account.channel() == work.channel())
                .filter(account -> acceptsAccount(work, account))
                .flatMap(account -> providers.find(account).stream()
                        .filter(provider -> provider.valid(account))
                        .flatMap(provider -> {
                            if (!provider.requiresSmsBinding()) {
                                return Stream.of(new Candidate(account, provider, null));
                            }
                            return configuration.binding(work.mapId(), account.accountCode()).stream()
                                    .filter(binding -> provider.validSmsBinding(
                                            binding.remoteTemplateId(),
                                            binding.variables().keySet()))
                                    .map(binding -> new Candidate(account, provider, binding));
                        }))
                .sorted(Comparator.comparingInt(
                        candidate -> tried.getOrDefault(candidate.account().accountCode(), 0)))
                .toList();
    }

    private void timeout(Work original, TaskExecution task, Attempts attempts) {
        String id = original.id();
        int started = attempts.started();
        boolean retry = Boolean.TRUE.equals(tx.execute(status -> {
            Work work = store.lock(id).orElseThrow();
            attempts.guard.lock();
            if (work.status().equals("SENDING")) {
                if (started == 0 || work.attemptNo() != started) {
                    return false;
                }
                store.finish(id, work.attemptNo(), "UNKNOWN", "DELIVERY_DEADLINE", null);
                return false;
            }
            if (work.status().equals("RETRY_WAIT") && work.attemptNo() != original.attemptNo()) {
                return true;
            }
            if (started != 0
                    || work.attemptNo() != original.attemptNo()
                    || !work.status().equals(original.status())
                    || (!work.status().equals("PENDING") && !work.status().equals("RETRY_WAIT"))) {
                return false;
            }
            if (!clock.instant().isBefore(work.expiresAt())) {
                store.expire(id);
                return false;
            }
            int attempt = store.start(work, null, null);
            return complete(work.id(), attempt, Outcome.retry("PREPARATION_TIMEOUT"), task);
        }));
        if (retry) {
            retryTask();
        }
    }

    private boolean recordDeferred(Work work, TaskExecution task, String reason, Attempts attempts) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Work latest = store.lock(work.id()).orElseThrow();
            attempts.guard.lock();
            if (attempts.cancelled() || Thread.currentThread().isInterrupted()) {
                return false;
            }
            if (latest.attemptNo() != work.attemptNo() || !latest.status().equals(work.status())) {
                return false;
            }
            if (!clock.instant().isBefore(latest.expiresAt())) {
                store.expire(latest.id());
                return false;
            }
            return complete(latest.id(), store.start(latest, null, null), Outcome.retry(reason), task);
        }));
    }

    private boolean finish(String id, int attempt, Outcome outcome, TaskExecution task) {
        return Boolean.TRUE.equals(tx.execute(status -> complete(id, attempt, outcome, task)));
    }

    private boolean complete(String id, int attempt, Outcome outcome, TaskExecution task) {
        boolean retry = outcome.result() == Result.RETRY_WAIT && task.attempts() < task.maxAttempts();
        String status = !retry && outcome.result() == Result.RETRY_WAIT
                ? "FAILED"
                : outcome.result().name();
        recordOutcome(id, attempt, status, outcome);
        return retry;
    }

    private void recordOutcome(String id, int attempt, String status, Outcome outcome) {
        String remote = outcome.remoteId();
        if (remote != null && remote.length() > 256) {
            remote = remote.substring(0, 256);
        }
        String reason = outcome.reason();
        if (reason != null && !reason.matches("[A-Z0-9_]{1,64}")) {
            reason = "ADAPTER_RESULT";
        }
        if (status.equals("RETRY_WAIT") && outcome.result() == Result.FAILED) {
            store.finish(id, attempt, status, outcome.result().name(), reason, remote);
        } else {
            store.finish(id, attempt, status, reason, remote);
        }
    }

    private static final class Attempts {
        private final TaskLeaseGuard guard;

        Attempts(TaskLeaseGuard guard) {
            this.guard = guard;
        }

        private volatile boolean cancelled;
        private int started;

        synchronized Pending start(Supplier<Pending> action) {
            Pending pending = action.get();
            if (pending != null) {
                started = pending.attempt();
            }
            return pending;
        }

        synchronized int started() {
            return started;
        }

        boolean cancelled() {
            return cancelled;
        }

        void cancel() {
            cancelled = true;
        }
    }

    private record Candidate(Account account, GotoneProvider provider, Binding binding) {}

    private record Pending(Work work, int attempt) {}
}
