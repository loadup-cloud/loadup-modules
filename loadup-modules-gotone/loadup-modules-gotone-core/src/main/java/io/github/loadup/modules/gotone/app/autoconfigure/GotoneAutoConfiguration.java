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
package io.github.loadup.modules.gotone.app.autoconfigure;

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.kms.KmsSecretManager;
import io.github.loadup.components.task.TaskTemplate;
import io.github.loadup.components.task.autoconfigure.TaskAutoConfiguration;
import io.github.loadup.modules.gotone.app.integration.GotoneHttp;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider;
import io.github.loadup.modules.gotone.app.integration.GotoneProviders;
import io.github.loadup.modules.gotone.app.integration.GotoneSecrets;
import io.github.loadup.modules.gotone.app.port.GotoneConfigurationPort;
import io.github.loadup.modules.gotone.app.port.GotoneDeliveryPort;
import io.github.loadup.modules.gotone.app.service.EmailDeliveryHandler;
import io.github.loadup.modules.gotone.app.service.GotoneAdministration;
import io.github.loadup.modules.gotone.app.service.GotoneDeliveryReconciliation;
import io.github.loadup.modules.gotone.app.service.GotoneSubmissionService;
import io.github.loadup.modules.gotone.app.service.GotoneTemplates;
import io.github.loadup.modules.gotone.app.service.InboxDeliveryHandler;
import io.github.loadup.modules.gotone.app.service.PushDeliveryHandler;
import io.github.loadup.modules.gotone.app.service.SmsDeliveryHandler;
import io.github.loadup.modules.gotone.app.service.WebhookDeliveryHandler;
import io.github.loadup.modules.gotone.infrastructure.repository.GotoneConfigurationStore;
import io.github.loadup.modules.gotone.infrastructure.repository.GotoneDeliveryStore;
import io.github.loadup.modules.gotone.infrastructure.repository.GotoneRows;
import io.github.loadup.modules.inbox.client.facade.InboxReceiver;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jdbc.core.JdbcAggregateTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Auto-configures the Gotone notification module. */
@AutoConfiguration(after = TaskAutoConfiguration.class)
@ConditionalOnBean(TaskTemplate.class)
@ConditionalOnProperty(prefix = "loadup.modules.gotone", name = "enabled", matchIfMissing = true)
@Import({
    GotoneSmsConfiguration.class,
    GotonePushConfiguration.class,
    GotoneWebhookConfiguration.class,
    GotoneSmtpConfiguration.class
})
public class GotoneAutoConfiguration {
    @Bean
    GotoneRows gotoneRows(IdGenerator ids, Clock clock) {
        return new GotoneRows(ids, clock);
    }

    @Bean
    GotoneConfigurationStore gotoneConfigurationStore(
            NamedParameterJdbcTemplate jdbc, JdbcAggregateTemplate aggregates, GotoneRows rows, JsonMapper json) {
        return new GotoneConfigurationStore(jdbc, aggregates, rows, json);
    }

    @Bean
    GotoneDeliveryStore gotoneDeliveryStore(
            JdbcClient jdbc, JdbcAggregateTemplate aggregates, GotoneRows rows, JsonMapper json) {
        return new GotoneDeliveryStore(jdbc, aggregates, rows, json);
    }

    @Bean
    GotoneTemplates gotoneTemplates(JsonMapper json) {
        return new GotoneTemplates(json);
    }

    @Bean
    GotoneSecrets gotoneSecrets(ObjectProvider<KmsSecretManager> kms, Environment environment) {
        return new GotoneSecrets(kms, environment);
    }

    @Bean
    @ConditionalOnMissingBean(GotoneHttp.class)
    GotoneHttp gotoneHttp() {
        return new GotoneHttp();
    }

    @Bean
    GotoneProviders gotoneProviders(List<GotoneProvider> providers) {
        return new GotoneProviders(providers);
    }

    @Bean(defaultCandidate = false)
    TransactionTemplate gotoneTransactions(PlatformTransactionManager transactionManager) {
        var tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }

    @Bean(destroyMethod = "shutdown", defaultCandidate = false)
    ExecutorService gotoneTransportExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    GotoneDeliveryReconciliation gotoneDeliveryReconciliation(
            GotoneDeliveryPort store,
            TaskTemplate tasks,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx) {
        return new GotoneDeliveryReconciliation(store, tasks, tx, clock);
    }

    @Bean
    GotoneSubmissionService gotoneSubmissionService(
            GotoneConfigurationPort configuration,
            GotoneDeliveryPort store,
            TaskTemplate tasks,
            Clock clock,
            JsonMapper json,
            GotoneTemplates templates,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            GotoneDeliveryReconciliation reconciliation) {
        return new GotoneSubmissionService(configuration, store, tasks, clock, json, templates, tx, reconciliation);
    }

    @Bean
    GotoneAdministration gotoneAdministration(
            GotoneConfigurationPort configuration,
            GotoneDeliveryPort store,
            GotoneSubmissionService submissions,
            GotoneTemplates templates,
            GotoneProviders providers,
            GotoneDeliveryReconciliation reconciliation,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            TaskTemplate tasks,
            Clock clock) {
        return new GotoneAdministration(
                configuration, store, submissions, templates, providers, reconciliation, tx, tasks, clock);
    }

    @Bean
    SmsDeliveryHandler gotoneSmsHandler(
            GotoneDeliveryPort store,
            GotoneConfigurationPort configuration,
            GotoneProviders providers,
            GotoneSecrets secrets,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            @Qualifier("gotoneTransportExecutor") ExecutorService executor) {
        return new SmsDeliveryHandler(store, configuration, providers, secrets, clock, tx, executor);
    }

    @Bean
    EmailDeliveryHandler gotoneEmailHandler(
            GotoneDeliveryPort store,
            GotoneConfigurationPort configuration,
            GotoneProviders providers,
            GotoneSecrets secrets,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            @Qualifier("gotoneTransportExecutor") ExecutorService executor) {
        return new EmailDeliveryHandler(store, configuration, providers, secrets, clock, tx, executor);
    }

    @Bean
    PushDeliveryHandler gotonePushHandler(
            GotoneDeliveryPort store,
            GotoneConfigurationPort configuration,
            GotoneProviders providers,
            GotoneSecrets secrets,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            @Qualifier("gotoneTransportExecutor") ExecutorService executor) {
        return new PushDeliveryHandler(store, configuration, providers, secrets, clock, tx, executor);
    }

    @Bean
    InboxDeliveryHandler gotoneInboxHandler(
            GotoneDeliveryPort store,
            InboxReceiver inbox,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx) {
        return new InboxDeliveryHandler(store, inbox, clock, tx);
    }

    @Bean
    WebhookDeliveryHandler gotoneWebhookHandler(
            GotoneDeliveryPort store,
            GotoneConfigurationPort configuration,
            GotoneProviders providers,
            GotoneSecrets secrets,
            Clock clock,
            @Qualifier("gotoneTransactions") TransactionTemplate tx,
            @Qualifier("gotoneTransportExecutor") ExecutorService executor) {
        return new WebhookDeliveryHandler(store, configuration, providers, secrets, clock, tx, executor);
    }
}
