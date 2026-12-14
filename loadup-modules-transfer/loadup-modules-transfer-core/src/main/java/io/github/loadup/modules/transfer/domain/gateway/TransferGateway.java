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
package io.github.loadup.modules.transfer.domain.gateway;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.modules.transfer.domain.model.TransferKind;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.domain.model.TransferTask;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence gateway for transfer tasks. */
public interface TransferGateway {
    void insert(TransferTask task, Map<String, String> options);

    List<String> waitingSources(int limit);

    boolean recordSourceCheck(String id, String source, TransferStatus next);

    boolean replaceFailedSource(String id, String expectedSource, String source, TransferStatus next);

    Optional<TransferTask> find(String id);

    PageResult<TransferTask> list(String ownerId, TransferKind kind, TransferStatus status, int page, int size);

    Map<String, String> options(String id);

    record Execution(String id, String queueId, long generation, long epoch, TransferStatus status, String checkpoint) {
        public Execution claimed() {
            return new Execution(id, queueId, generation, epoch + 1, TransferStatus.RUNNING, checkpoint);
        }
    }

    void bind(String id, long generation, String queueId);

    Execution lockExecution(String id);

    List<Execution> stalled(LocalDateTime before, int limit);

    /** Claims a QUEUED execution and returns its immutable RUNNING identity. */
    Execution start(Execution execution);

    /** Takes over a RUNNING execution with a fresh epoch and returns the new identity. */
    Execution resumeChunk(Execution execution);

    void checkpoint(Execution execution, String cursor);

    void review(Execution execution, String reason);

    void checked(Execution execution);

    void resolve(String id, long generation, String actor, String evidence, boolean completed);

    void progress(Execution execution, long processed, long total);

    void succeed(Execution execution, String resultFileId);

    void fail(Execution execution, String message);

    boolean requeue(String id);
}
