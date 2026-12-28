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

import io.github.loadup.components.task.GuardedTaskHandler;
import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskLeaseGuard;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort.Work;
import io.github.loadup.modules.gotone.client.Gotone.Channel;
import java.time.Clock;
import org.springframework.transaction.support.TransactionTemplate;

/** Base task handler that executes one Gotone delivery. */
public abstract class GotoneDeliveryHandler implements GuardedTaskHandler {
    protected final GotoneDeliveryPort store;
    protected final Clock clock;
    protected final TransactionTemplate tx;
    private final Channel channel;

    protected GotoneDeliveryHandler(Channel channel, GotoneDeliveryPort store, Clock clock, TransactionTemplate tx) {
        this.channel = channel;
        this.store = store;
        this.clock = clock;
        this.tx = tx;
    }

    @Override
    public final String taskType() {
        return GotoneSubmissionService.taskType(channel);
    }

    @Override
    public final void handle(TaskExecution task, TaskLeaseGuard guard) {
        String id = GotoneSubmissionService.id(task.bizId());
        if (!task.bizId().equals(task.payload())) {
            throw new IllegalArgumentException("Invalid Gotone task");
        }
        deliver(id, task, guard);
    }

    protected abstract void deliver(String id, TaskExecution task, TaskLeaseGuard guard);

    protected final Work readWork(String id, TaskLeaseGuard guard) {
        Work work = store.lock(id).orElse(null);
        guard.lock();
        if (work == null) {
            return null;
        }
        if (work.channel() != channel) {
            throw new IllegalArgumentException("Gotone task channel mismatch");
        }
        switch (work.status()) {
            case "SENDING" -> store.finish(id, work.attemptNo(), "UNKNOWN", "WORKER_LOST", null);
            case "PENDING", "RETRY_WAIT" -> {
                if (clock.instant().isBefore(work.expiresAt())) {
                    return work;
                }
                store.expire(id);
            }
            default -> {}
        }
        return null;
    }
}
