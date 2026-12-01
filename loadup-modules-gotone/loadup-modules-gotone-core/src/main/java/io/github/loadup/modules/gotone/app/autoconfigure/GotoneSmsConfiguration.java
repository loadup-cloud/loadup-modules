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
import io.github.loadup.modules.gotone.app.integration.sms.AliyunSmsGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.sms.TencentSmsGotoneProvider;
import io.github.loadup.modules.gotone.app.integration.sms.TwilioSmsProvider;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;

class GotoneSmsConfiguration {
    @Bean
    GotoneProvider twilioGotoneProvider(GotoneHttp http, JsonMapper json) {
        return new TwilioSmsProvider(http, json);
    }

    @Bean
    GotoneProvider aliyunGotoneProvider(GotoneHttp http, JsonMapper json, Clock clock) {
        return new AliyunSmsGotoneProvider(http, json, clock);
    }

    @Bean
    GotoneProvider tencentSmsGotoneProvider(GotoneHttp http, JsonMapper json, Clock clock) {
        return new TencentSmsGotoneProvider(http, json, clock);
    }
}
