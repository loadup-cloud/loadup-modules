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
package io.github.loadup.modules.approval.domain;

import static io.github.loadup.modules.approval.client.Approval.Action;
import static io.github.loadup.modules.approval.client.Approval.AssignmentChange;
import static io.github.loadup.modules.approval.client.Approval.Business;
import static io.github.loadup.modules.approval.client.Approval.Definition;
import static io.github.loadup.modules.approval.client.Approval.Instance;
import static io.github.loadup.modules.approval.client.Approval.Spec;
import static io.github.loadup.modules.approval.client.Approval.Start;
import static io.github.loadup.modules.approval.client.Approval.Status;
import static io.github.loadup.modules.approval.client.Approval.Step;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence operations used by approval use cases. */
public interface ApprovalRepository {
    String nextId();

    String json(Object value);

    <T> T read(String value, Class<T> type);

    String hash(Object value);

    void lockFlow(String app, String flow);

    boolean insertDraft(String id, String app, String flow, Spec spec, String actor);

    void updateDraft(String id, Spec spec, String actor);

    void publishDefinition(String id, String app, String flow, String actor);

    void retireDefinition(String id, String actor);

    Optional<String> businessContentHash(String app, String flow, Business business);

    boolean createInstance(String id, Definition definition, String actor, Start command, String key, String digest);

    void insertSteps(String instanceId, List<Step> steps);

    void assignUser(String stepId, String userId);

    void completeStep(String stepId, Status status, String actor);

    void activateStep(String stepId);

    void cancelOpenSteps(String instanceId);

    void advanceInstance(String instanceId, Status status, boolean terminal);

    void bindDeliveryTask(String instanceId, String taskId);

    void markDelivered(String instanceId);

    void appendAction(
            Instance result,
            String actor,
            String key,
            String digest,
            String action,
            String stepId,
            String principal,
            String reason,
            List<AssignmentChange> changes);

    List<Definition> definitions(String app, int offset, int limit);

    Optional<Definition> definition(String app, String id);

    Optional<Definition> active(String app, String flow);

    int nextDefinitionVersion(String app, String flow);

    Optional<Record> instance(String app, String id, boolean lock);

    Optional<Record> byStartKey(String app, String key);

    List<Instance> instances(String app, String subject, boolean readAll, int offset, int limit);

    List<String> pendingIds(String app, String userId, List<String> roles, int offset, int limit);

    List<Step> steps(String id);

    Optional<String> stepInstance(String app, String stepId);

    Optional<Receipt> receipt(String id, String key);

    List<Action> actions(String id);

    /**
     * Stored approval instance row.
     *
     * @param instance approval instance
     * @param definitionId definition identifier
     * @param requestHash digest of the original start request
     * @param deliveryTaskId outcome delivery task identifier
     * @param deliveredAt outcome delivery time, or {@code null} while pending
     */
    record Record(
            Instance instance, String definitionId, String requestHash, String deliveryTaskId, Instant deliveredAt) {}

    /**
     * Idempotent mutation receipt.
     *
     * @param actor actor user identifier
     * @param hash request digest
     * @param result resulting approval instance
     */
    record Receipt(String actor, String hash, Instance result) {}
}
