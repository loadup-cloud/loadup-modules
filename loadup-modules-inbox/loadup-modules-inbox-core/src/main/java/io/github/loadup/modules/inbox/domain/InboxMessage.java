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
package io.github.loadup.modules.inbox.domain;

import io.github.loadup.commons.json.ToStringAsJson;
import java.time.LocalDateTime;

/**
 * Inbox message.
 *
 * @param id message id
 * @param recipientId recipient user identifier
 * @param senderId sender identifier
 * @param category message category
 * @param title title
 * @param body message body
 * @param actionUrl application-relative action URL
 * @param readAt read time, or {@code null} when unread
 * @param createdAt creation time
 */
public record InboxMessage(
        String id,
        String recipientId,
        String senderId,
        String category,
        String title,
        String body,
        String actionUrl,
        LocalDateTime readAt,
        LocalDateTime createdAt) {
    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
