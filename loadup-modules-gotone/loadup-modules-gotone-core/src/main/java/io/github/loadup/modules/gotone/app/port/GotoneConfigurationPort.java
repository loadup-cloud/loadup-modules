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

import io.github.loadup.modules.gotone.client.Gotone.Account;
import io.github.loadup.modules.gotone.client.Gotone.Route;
import io.github.loadup.modules.gotone.client.Gotone.SmsBinding;
import io.github.loadup.modules.gotone.client.Gotone.Template;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface GotoneConfigurationPort {
    List<Route> routes();

    Optional<Revision> active(String code);

    List<Route> drafts(String actor);

    void saveDraft(Route route, String actor);

    Route publish(Route route, String actor);

    Route restore(String code, int number, int expectedVersion, String actor);

    List<Account> accounts();

    Optional<Account> account(String code);

    Account saveAccount(Account account);

    List<SmsBinding> smsBindings();

    void saveSmsBinding(SmsBinding binding);

    Optional<Binding> binding(String mapId, String account);

    /**
     * Channel template with its configuration id.
     *
     * @param id configuration id
     * @param template channel template
     */
    record MappedTemplate(String id, Template template) {}

    /**
     * Published route revision.
     *
     * @param number revision number
     * @param parameters required template parameters
     * @param templates channel templates
     */
    record Revision(int number, List<String> parameters, List<MappedTemplate> templates) {}

    /**
     * Provider SMS template binding.
     *
     * @param remoteTemplateId provider template id
     * @param remoteSignature provider signature
     * @param variables template variable mapping
     */
    record Binding(String remoteTemplateId, String remoteSignature, Map<String, String> variables) {}
}
