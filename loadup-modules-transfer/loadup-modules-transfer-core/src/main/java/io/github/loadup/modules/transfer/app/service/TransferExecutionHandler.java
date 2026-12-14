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
package io.github.loadup.modules.transfer.app.service;

import io.github.loadup.components.task.GuardedTaskHandler;
import io.github.loadup.components.task.TaskExecution;
import io.github.loadup.components.task.TaskLeaseGuard;

public record TransferExecutionHandler(TransferTaskService service) implements GuardedTaskHandler {
    @Override
    public String taskType() {
        return "transfer.execute";
    }

    @Override
    public void handle(TaskExecution event, TaskLeaseGuard guard) throws Exception {
        service.execute(event, guard);
    }
}
