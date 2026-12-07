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
package io.github.loadup.modules.form.client;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Value types and definitions of form fields, groups, and templates. */
public final class FormDefinitions {
    public static final String ROOT = "ROOT";

    private FormDefinitions() {}

    /** Value type of a form field. */
    public enum ValueType {
        TEXT,
        INTEGER,
        DECIMAL,
        BOOLEAN,
        DATE,
        ENUM
    }

    /** Rendering widget of a form field. */
    public enum Widget {
        TEXT,
        TEXTAREA,
        NUMBER,
        CHECKBOX,
        DATE,
        SELECT,
        MULTI_SELECT
    }

    /** Lifecycle state of a field group or template version. */
    public enum Status {
        DRAFT,
        PUBLISHED,
        RETIRED
    }

    /** Kind of form definition. */
    public enum Kind {
        GROUP,
        TEMPLATE
    }

    /** Source of a resolved field value. */
    public enum Origin {
        GROUP_DEFAULT,
        TEMPLATE_DEFAULT,
        GROUP_LOCKED,
        TEMPLATE_LOCKED,
        USER
    }

    /**
     * Field definition with its value type, options and constraints.
     *
     * @param key field key
     * @param type value type
     * @param multiple whether multiple values are allowed
     * @param valueSetCode value set code for enumerated fields
     * @param unit unit of measure
     * @param label display label
     * @param description description
     * @param options selectable options
     * @param constraints validation constraints
     */
    @Schema(name = "FormField", description = "Field definition with its value type, options and constraints")
    public record Field(
            String key,
            ValueType type,
            boolean multiple,
            String valueSetCode,
            String unit,
            String label,
            String description,
            List<Option> options,
            Constraints constraints) {}

    /**
     * Selectable value for an enumeration field.
     *
     * @param code option code
     * @param label display label
     */
    @Schema(name = "FormOption", description = "Selectable value for an enumeration field")
    public record Option(String code, String label) {}

    /**
     * Limits applied when validating a field value.
     *
     * @param min minimum value
     * @param max maximum value
     * @param maxLength maximum text length
     */
    @Schema(name = "FormConstraints", description = "Limits applied when validating a field value")
    public record Constraints(String min, String max, Integer maxLength) {}

    /**
     * Published version of a field definition.
     *
     * @param id field version identifier
     * @param namespace owning namespace
     * @param version version number
     * @param systemOwned whether the version is system-owned
     * @param field field definition
     */
    @Schema(name = "FormFieldVersion", description = "Published version of a field definition")
    public record FieldVersion(String id, String namespace, int version, boolean systemOwned, Field field) {}

    /**
     * Placement and default value for a field within a group.
     *
     * @param fieldVersionId field version identifier
     * @param section display section
     * @param widget rendering widget
     * @param required whether the field is required
     * @param locked whether the field is locked
     * @param templateOverrideAllowed whether templates may override the field
     * @param initialValue default or locked JSON value matching the field type
     */
    @Schema(name = "FormPlacement", description = "Placement and default value for a field within a group")
    public record Placement(
            String fieldVersionId,
            String section,
            Widget widget,
            boolean required,
            boolean locked,
            boolean templateOverrideAllowed,

            @Schema(description = "Default or locked JSON value matching the field type")
            JsonNode initialValue) {}

    /**
     * Ordered field placements.
     *
     * @param fields field placements
     */
    @Schema(name = "FormGroup", description = "Ordered field placements")
    public record Group(List<Placement> fields) {}

    /**
     * Template override for an item field.
     *
     * @param required whether the field is required
     * @param locked whether the field is locked
     * @param allowedOptions allowed option codes
     * @param initialValue initial JSON value
     */
    @Schema(name = "FormRule", description = "Template override for an item field")
    public record Rule(boolean required, boolean locked, Set<String> allowedOptions, JsonNode initialValue) {}

    /**
     * Field group reference and overrides in a template version.
     *
     * @param itemKey item key
     * @param groupVersionId referenced field group version
     * @param required whether the item is required
     * @param defaultSelected whether the item is selected by default
     * @param rules template overrides keyed by field key
     */
    @Schema(name = "FormItem", description = "Field group reference and overrides in a template version")
    public record Item(
            String itemKey,
            String groupVersionId,
            boolean required,
            boolean defaultSelected,

            @Schema(description = "Template overrides keyed by field key")
            Map<String, Rule> rules) {}

    /**
     * Ordered items in a form template.
     *
     * @param items template items
     */
    @Schema(name = "FormTemplate", description = "Ordered items in a form template")
    public record Template(List<Item> items) {}

    /**
     * New or updated group or template draft.
     *
     * @param code definition code
     * @param version version number
     * @param expectedRowVersion current row version when updating, or {@code null} when creating
     * @param definition group or template definition
     * @param <T> definition payload type
     */
    @Schema(description = "New or updated group or template draft")
    public record Save<T>(
            String code,
            int version,

            @Schema(description = "Omit when creating a version. Supply the current rowVersion when updating.")
            Long expectedRowVersion,

            T definition) {}

    /**
     * Stored version of a field group or template.
     *
     * @param id version identifier
     * @param code definition code
     * @param version version number
     * @param rowVersion current revision used for updates, publishing or retirement
     * @param status version status
     * @param definition group or template definition
     * @param <T> definition payload type
     */
    @Schema(description = "Stored version of a field group or template")
    public record Version<T>(
            String id,
            String code,
            int version,

            @Schema(description = "Current revision used for updates, publishing or retirement")
            long rowVersion,

            Status status,
            T definition) {}

    /**
     * Resolved field and rendering settings.
     *
     * @param field field definition
     * @param fieldVersionId field version identifier
     * @param section display section
     * @param widget rendering widget
     * @param required whether the field is required
     * @param locked whether the field is locked
     * @param initialValue resolved initial value
     * @param initialOrigin source of the initial value
     */
    @Schema(name = "FormFieldSchema", description = "Resolved field and rendering settings")
    public record FieldSchema(
            Field field,
            String fieldVersionId,
            String section,
            Widget widget,
            boolean required,
            boolean locked,
            JsonNode initialValue,
            Origin initialOrigin) {}

    /**
     * Resolved item and its renderable fields.
     *
     * @param itemKey item key
     * @param required whether the item is required
     * @param defaultSelected whether the item is selected by default
     * @param fields resolved fields
     */
    @Schema(name = "FormItemSchema", description = "Resolved item and its renderable fields")
    public record ItemSchema(String itemKey, boolean required, boolean defaultSelected, List<FieldSchema> fields) {}

    /**
     * Resolved template with its items and fields.
     *
     * @param id release ID used to start a form instance
     * @param templateVersionId template version identifier
     * @param code template code
     * @param version release version
     * @param items resolved items
     */
    @Schema(name = "FormRelease", description = "Resolved template with its items and fields")
    public record Release(
            @Schema(description = "Release ID used to start a form instance")
            String id,

            String templateVersionId,
            String code,
            int version,
            List<ItemSchema> items) {}
}
