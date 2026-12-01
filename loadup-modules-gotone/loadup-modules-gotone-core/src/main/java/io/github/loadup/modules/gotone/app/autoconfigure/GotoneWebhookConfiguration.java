/*
 * Copyright (C) 2026 LoadUp Cloud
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
package io.github.loadup.modules.gotone.app.autoconfigure;

import io.github.loadup.modules.gotone.app.integration.GotoneHttp;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider;
import io.github.loadup.modules.gotone.app.integration.webhook.DingtalkWebhookGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.webhook.FeishuWebhookGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.webhook.WebhookGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.webhook.WecomWebhookGotoneProvider;
import java.time.Clock;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

class GotoneWebhookConfiguration {
    @Bean
    GotoneProvider dingtalkWebhookGotoneProvider(GotoneHttp http, JsonMapper json, Clock clock) {
        return new DingtalkWebhookGotoneProvider(http, json, clock);
    }

    @Bean
    GotoneProvider wecomWebhookGotoneProvider(GotoneHttp http, JsonMapper json) {
        return new WecomWebhookGotoneProvider(http, json);
    }

    @Bean
    GotoneProvider feishuWebhookGotoneProvider(GotoneHttp http, JsonMapper json, Clock clock) {
        return new FeishuWebhookGotoneProvider(http, json, clock);
    }

    @Bean
    GotoneProvider webhookGotoneProvider(GotoneHttp http, Environment environment) {
        Set<String> hosts = Arrays.stream(environment
                        .getProperty("loadup.modules.gotone.webhook.allowed-hosts", "")
                        .split(","))
                .map(host -> host.strip().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty())
                .collect(Collectors.toSet());
        return new WebhookGotoneProvider(http, hosts);
    }
}
