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
package io.github.loadup.modules.audit.domain.model;

import io.github.loadup.commons.json.ToStringAsJson;
import java.time.LocalDateTime;

/**
 * Audit event.
 *
 * @param id event id
 * @param actorId actor identifier
 * @param action audited action
 * @param method HTTP request method
 * @param path HTTP request path
 * @param outcome outcome
 * @param traceId trace identifier for request diagnostics
 * @param occurredAt event time
 */
public record AuditEvent(
        String id,
        String actorId,
        String action,
        String method,
        String path,
        String outcome,
        String traceId,
        LocalDateTime occurredAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
