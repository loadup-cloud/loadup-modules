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
package io.github.loadup.modules.form.domain;

import static io.github.loadup.modules.form.client.FormDefinitions.Field;
import static io.github.loadup.modules.form.client.FormDefinitions.FieldVersion;
import static io.github.loadup.modules.form.client.FormDefinitions.Kind;
import static io.github.loadup.modules.form.client.FormDefinitions.Origin;
import static io.github.loadup.modules.form.client.FormDefinitions.Release;
import static io.github.loadup.modules.form.client.FormDefinitions.Status;
import static io.github.loadup.modules.form.client.FormDefinitions.ValueType;
import static io.github.loadup.modules.form.client.FormDefinitions.Version;

import io.github.loadup.modules.form.client.FormInstances.Value;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Persistence operations used by form use cases. */
public interface FormRepository {
    Identity fieldIdentity(String id, String namespace, Field field, boolean systemOwned);

    void insertField(String id, String fieldId, int version, Field field);

    FieldVersion fieldVersion(String fieldId, int version);

    Optional<FieldVersion> field(String namespace, String id);

    List<FieldVersion> fields(String namespace, String prefix, int offset, int limit);

    boolean insertDefinition(String namespace, Kind kind, Version<?> version);

    <T> Optional<Version<T>> definition(String namespace, Kind kind, String id, Class<T> type, boolean lock);

    <T> Optional<Version<T>> definition(
            String namespace, Kind kind, String code, int version, Class<T> type, boolean lock);

    <T> List<Version<T>> definitions(String namespace, Kind kind, Class<T> type, int offset, int limit);

    void saveDefinition(String id, Object definition);

    void setStatus(String id, Status status);

    void insertRelease(Release release);

    Optional<Release> releaseForTemplate(String templateVersionId);

    Optional<Release> release(String namespace, String id, boolean publishedOnly);

    boolean insertInstance(String namespace, String actor, String id, String releaseId, String requestKey);

    Optional<Instance> byStartKey(String namespace, String actor, String key);

    Optional<Instance> instance(String namespace, String actor, String id, boolean lock);

    Set<String> selectedItems(String instanceId);

    Map<String, Map<String, Value>> values(String instanceId);

    void replaceSelection(String id, Set<String> selected);

    void insertValue(String id, String item, String fieldVersionId, JsonNode value, Origin origin);

    void advanceInstance(String id, String submitKey);

    /**
     * Field identity recorded for a form instance.
     *
     * @param id field version identifier
     * @param type value type
     * @param multiple whether multiple values are allowed
     * @param valueSetCode value set code
     * @param unit unit of measure
     * @param systemOwned whether the field is system-owned
     */
    record Identity(
            String id, ValueType type, boolean multiple, String valueSetCode, String unit, boolean systemOwned) {}

    /**
     * Stored form instance row.
     *
     * @param id instance identifier
     * @param releaseId release identifier
     * @param rowVersion current row version
     * @param submitKey idempotency key of the submission
     */
    record Instance(String id, String releaseId, long rowVersion, String submitKey) {}
}
