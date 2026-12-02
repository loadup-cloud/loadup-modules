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
package io.github.loadup.modules.form.app;

import static io.github.loadup.modules.form.client.FormDefinitions.ROOT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.form.client.FormCatalog;
import io.github.loadup.modules.form.client.FormDefinitions.Field;
import io.github.loadup.modules.form.client.FormDefinitions.Group;
import io.github.loadup.modules.form.client.FormDefinitions.Item;
import io.github.loadup.modules.form.client.FormDefinitions.Placement;
import io.github.loadup.modules.form.client.FormDefinitions.Save;
import io.github.loadup.modules.form.client.FormDefinitions.Template;
import io.github.loadup.modules.form.client.FormDefinitions.ValueType;
import io.github.loadup.modules.form.client.FormDefinitions.Widget;
import io.github.loadup.modules.form.client.FormException;
import io.github.loadup.modules.form.client.FormInstances.Detail;
import io.github.loadup.modules.form.client.FormInstances.SaveDraft;
import io.github.loadup.modules.form.client.FormInstances.Start;
import io.github.loadup.modules.form.client.FormRuntime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

@SpringBootTest(
        classes = FormDraftPipelineIT.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "loadup.database.schema=form_draft_it",
            "spring.flyway.locations=classpath:db/migration/modules/postgresql/form"
        })
@ActiveProfiles("test")
@EnableTestContainers(value = ContainerType.POSTGRESQL, reuse = false)
class FormDraftPipelineIT {
    private static final String ACTOR = "drafter";
    private static final String FIELD = "NOTE";
    private final FormCatalog catalog;
    private final FormRuntime runtime;
    private final TransactionTemplate transactions;
    private String namespace;
    private String releaseId;

    @Autowired
    FormDraftPipelineIT(FormCatalog catalog, FormRuntime runtime, PlatformTransactionManager manager) {
        this.catalog = catalog;
        this.runtime = runtime;
        this.transactions = new TransactionTemplate(manager);
    }

    @BeforeEach
    void publishForm() {
        namespace = "DRAFT_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        var field = catalog.publishField(
                namespace, 1, new Field(FIELD, ValueType.TEXT, false, null, null, "Note", null, List.of(), null));
        var group = catalog.saveGroup(
                namespace,
                new Save<>(
                        "NOTES",
                        1,
                        null,
                        new Group(List.of(new Placement(field.id(), null, Widget.TEXT, false, false, false, null)))));
        var published = catalog.publishGroup(namespace, group.id(), group.rowVersion());
        var template = catalog.saveTemplate(
                namespace,
                new Save<>(
                        "DRAFT_FORM",
                        1,
                        null,
                        new Template(List.of(new Item(ROOT, published.id(), true, true, Map.of())))));
        releaseId = catalog.publishTemplate(namespace, template.id(), template.rowVersion())
                .id();
    }

    @Test
    void invalidReplacementRollsBackTheOriginalFieldsAndVersion() {
        var created = start();
        var saved = save(created, JsonNodeFactory.instance.stringNode("original"));
        assertThat(saved.rowVersion()).isEqualTo(created.rowVersion() + 1);
        assertThat(note(saved)).isEqualTo("original");
        assertThat(runtime.detail(namespace, ACTOR, created.id())).isEqualTo(saved);

        assertThatThrownBy(() -> save(saved, JsonNodeFactory.instance.numberNode(9)))
                .isInstanceOfSatisfying(
                        FormException.class,
                        failure -> assertThat(failure.code()).isEqualTo(FormException.Code.INVALID_VALUE));
        assertThat(runtime.detail(namespace, ACTOR, created.id())).isEqualTo(saved);
    }

    @Test
    void draftSaveJoinsTheCallerTransaction() {
        var created = start();
        transactions.executeWithoutResult(status -> {
            assertThat(note(save(created, JsonNodeFactory.instance.stringNode("not committed"))))
                    .isEqualTo("not committed");
            status.setRollbackOnly();
        });
        assertThat(runtime.detail(namespace, ACTOR, created.id())).isEqualTo(created);
    }

    @Test
    void concurrentSavesOnTheSameVersionOnlyCommitOneWrite() throws Exception {
        var created = start();
        var starting = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> compete(created, "first", starting));
            var second = executor.submit(() -> compete(created, "second", starting));
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        var stored = runtime.detail(namespace, ACTOR, created.id());
        assertThat(stored.rowVersion()).isEqualTo(created.rowVersion() + 1);
        assertThat(note(stored)).isIn("first", "second");
    }

    private boolean compete(Detail draft, String value, CyclicBarrier starting) throws Exception {
        starting.await(10, TimeUnit.SECONDS);
        try {
            save(draft, JsonNodeFactory.instance.stringNode(value));
            return true;
        } catch (FormException failure) {
            assertThat(failure.code()).isEqualTo(FormException.Code.CONFLICT);
            return false;
        }
    }

    private Detail start() {
        return runtime.start(
                namespace, ACTOR, new Start(releaseId, UUID.randomUUID().toString()));
    }

    private Detail save(Detail draft, JsonNode value) {
        return runtime.saveDraft(
                namespace,
                ACTOR,
                new SaveDraft(draft.id(), draft.rowVersion(), Set.of(ROOT), Map.of(ROOT, Map.of(FIELD, value))));
    }

    private static String note(Detail detail) {
        return detail.values().get(ROOT).get(FIELD).value().asString();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {
        @Bean
        IdGenerator idGenerator() {
            return () -> UUID.randomUUID().toString();
        }
    }
}
