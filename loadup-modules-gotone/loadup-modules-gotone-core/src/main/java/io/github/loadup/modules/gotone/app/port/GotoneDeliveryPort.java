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
package io.github.loadup.modules.gotone.app.port;

import io.github.loadup.modules.gotone.client.Gotone.Channel;
import io.github.loadup.modules.gotone.client.Gotone.Delivery;
import io.github.loadup.modules.gotone.client.Gotone.Receipt;
import io.github.loadup.modules.gotone.client.Gotone.Resolution;
import io.github.loadup.modules.gotone.client.Gotone.Retry;
import io.github.loadup.modules.gotone.client.Gotone.Target;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface GotoneDeliveryPort {
    Optional<StoredRequest> existing(String source, String key);

    Receipt insertRequest(
            String source,
            String key,
            String digest,
            String code,
            int revision,
            String sender,
            Map<String, String> parameters,
            Instant accepted,
            Instant expires,
            int targetCount);

    String insertDelivery(
            String requestId,
            String mapId,
            Channel channel,
            String targetKey,
            Snapshot snapshot,
            String sender,
            Instant expires);

    Receipt receipt(String id, String source);

    List<Receipt> recent();

    List<Delivery> deliveries(String request);

    Map<String, Integer> triedAccounts(String delivery);

    Optional<Work> lock(String id);

    int start(Work work, String account, Integer version);

    void finish(String id, int attempt, String status, String reason, String remoteId);

    void finish(String id, int attempt, String deliveryStatus, String attemptStatus, String reason, String remoteId);

    void failWaiting(String id, int attempt);

    void expire(String id);

    void retry(Work work, Retry retry, String actor);

    void resolve(Work work, Resolution resolution, String actor);

    /**
     * Stored notification request with its digest.
     *
     * @param receipt request receipt
     * @param digest request digest used for idempotency
     */
    record StoredRequest(Receipt receipt, String digest) {}

    /**
     * Delivery snapshot captured when planning.
     *
     * @param target delivery target
     * @param fields rendered template fields
     * @param parameters route parameters
     */
    record Snapshot(Target target, Map<String, String> fields, Map<String, String> parameters) {}

    /**
     * Delivery work item awaiting execution.
     *
     * @param id delivery id
     * @param mapId service channel mapping id
     * @param channel delivery channel
     * @param status delivery status
     * @param attemptNo attempt number
     * @param senderId sender identity
     * @param expiresAt delivery deadline
     * @param snapshot delivery snapshot
     */
    record Work(
            String id,
            String mapId,
            Channel channel,
            String status,
            int attemptNo,
            String senderId,
            Instant expiresAt,
            Snapshot snapshot) {}
}
