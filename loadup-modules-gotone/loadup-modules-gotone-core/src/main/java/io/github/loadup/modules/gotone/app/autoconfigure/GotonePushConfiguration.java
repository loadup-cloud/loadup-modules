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
import io.github.loadup.modules.gotone.app.integration.push.FcmGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.push.HuaweiPushGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.push.JpushGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.push.XiaomiPushGotoneProvider;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;

class GotonePushConfiguration {
    @Bean
    GotoneProvider fcmGotoneProvider(GotoneHttp http, JsonMapper json, Clock clock) {
        return new FcmGotoneProvider(http, json, clock);
    }

    @Bean
    GotoneProvider jpushGotoneProvider(GotoneHttp http, JsonMapper json) {
        return new JpushGotoneProvider(http, json);
    }

    @Bean
    GotoneProvider xiaomiPushGotoneProvider(GotoneHttp http, JsonMapper json) {
        return new XiaomiPushGotoneProvider(http, json);
    }

    @Bean
    GotoneProvider huaweiPushGotoneProvider(GotoneHttp http, JsonMapper json) {
        return new HuaweiPushGotoneProvider(http, json);
    }
}
