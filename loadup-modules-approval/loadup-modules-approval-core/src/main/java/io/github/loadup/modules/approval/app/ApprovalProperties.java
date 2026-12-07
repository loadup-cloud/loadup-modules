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
package io.github.loadup.modules.approval.app;

import java.net.URI;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Approval module settings.
 *
 * @param webhooks outcome webhook targets keyed by application code
 */
@ConfigurationProperties("loadup.modules.approval")
public record ApprovalProperties(Map<String, Webhook> webhooks) {
    public ApprovalProperties {
        webhooks = webhooks == null ? Map.of() : Map.copyOf(webhooks);
    }

    /**
     * Outcome webhook target.
     *
     * @param url webhook URL
     * @param bearerToken bearer token sent with webhook calls
     */
    public record Webhook(URI url, String bearerToken) {
        @Override
        public String toString() {
            return "Webhook[url=" + url + "]";
        }
    }
}
