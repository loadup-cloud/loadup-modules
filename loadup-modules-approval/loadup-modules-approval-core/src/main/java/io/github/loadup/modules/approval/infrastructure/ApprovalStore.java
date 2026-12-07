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
package io.github.loadup.modules.approval.infrastructure;

import static io.github.loadup.modules.approval.client.Approval.Action;
import static io.github.loadup.modules.approval.client.Approval.AssignmentChange;
import static io.github.loadup.modules.approval.client.Approval.Business;
import static io.github.loadup.modules.approval.client.Approval.Definition;
import static io.github.loadup.modules.approval.client.Approval.Instance;
import static io.github.loadup.modules.approval.client.Approval.Rule;
import static io.github.loadup.modules.approval.client.Approval.Spec;
import static io.github.loadup.modules.approval.client.Approval.Start;
import static io.github.loadup.modules.approval.client.Approval.Status;
import static io.github.loadup.modules.approval.client.Approval.Step;

import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.database.jdbc.JdbcDialect;
import io.github.loadup.components.database.jdbc.JdbcInsert;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** JDBC store for approval definitions, instances, and delivery state. */
public final class ApprovalStore {
    private static final String INSTANCES = """
        SELECT i.*, d.version FROM approval_instance i JOIN approval_definition d ON d.id = i.definition_id
        """;
    private final JdbcTemplate template;
    private final IdGenerator ids;
    private final JdbcClient jdbc;
    private final String lockFlowSql;
    private final JsonMapper json = JsonMapper.builder().build();

    public ApprovalStore(JdbcTemplate template, IdGenerator ids) {
        this.template = template;
        this.ids = ids;
        this.jdbc = JdbcClient.create(template);
        JdbcDialect dialect = JdbcDialect.detect(template);
        String lockRow = "INSERT INTO approval_flow_lock (app_code, flow_key) VALUES (?, ?) ";
        this.lockFlowSql = dialect == JdbcDialect.MYSQL
                ? lockRow + "ON DUPLICATE KEY UPDATE flow_key = flow_key"
                : lockRow + "ON CONFLICT (app_code, flow_key) DO UPDATE SET flow_key = EXCLUDED.flow_key";
    }

    public String nextId() {
        return ids.generate();
    }

    private JdbcClient.StatementSpec sql(String statement, Object... parameters) {
        return jdbc.sql(statement).params(Arrays.asList(parameters));
    }

    public String json(Object value) {
        return json.writeValueAsString(value);
    }

    public <T> T read(String value, Class<T> type) {
        return json.readValue(value, type);
    }

    public String hash(Object value) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(json(value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public void lockFlow(String app, String flow) {
        template.update(lockFlowSql, app, flow);
    }

    public boolean insertDraft(String id, String app, String flow, Spec spec, String actor) {
        return JdbcInsert.ifAbsent(
                        template,
                        null,
                        """
                INSERT INTO approval_definition
                  (id, app_code, flow_key, version, name, status, spec_jsonb, spec_hash, revision, created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, 'DRAFT', ?, ?, 1, ?, ?)
                """,
                        id,
                        app,
                        flow,
                        nextDefinitionVersion(app, flow),
                        spec.name(),
                        json(spec),
                        hash(spec),
                        actor,
                        actor)
                != 0;
    }

    public void updateDraft(String id, Spec spec, String actor) {
        sql("""
                UPDATE approval_definition SET name = ?, spec_jsonb = ?, spec_hash = ?,
                  revision = revision + 1, updated_by = ? WHERE id = ?
                """, spec.name(), json(spec), hash(spec), actor, id).update();
    }

    public void publishDefinition(String id, String app, String flow, String actor) {
        sql("""
                UPDATE approval_definition SET status = 'RETIRED', retired_by = ?, retired_at = now(),
                  revision = revision + 1, updated_by = ?
                WHERE app_code = ? AND flow_key = ? AND status = 'ACTIVE'
                """, actor, actor, app, flow).update();
        sql("""
                UPDATE approval_definition SET status = 'ACTIVE', published_at = now(), published_by = ?,
                  revision = revision + 1, updated_by = ? WHERE id = ?
                """, actor, actor, id).update();
    }

    public void retireDefinition(String id, String actor) {
        sql("""
                UPDATE approval_definition SET status = 'RETIRED', retired_by = ?, retired_at = now(),
                  revision = revision + 1, updated_by = ? WHERE id = ?
                """, actor, actor, id).update();
    }

    public Optional<String> businessContentHash(String app, String flow, Business business) {
        return sql("""
                SELECT content_hash FROM approval_instance WHERE app_code = ? AND flow_key = ?
                  AND business_type = ? AND business_id = ? AND business_version = ? LIMIT 1
                """, app, flow, business.type(), business.id(), business.version())
                .query(String.class)
                .optional();
    }

    public boolean createInstance(
            String id, Definition definition, String actor, Start command, String key, String digest) {
        Business business = command.business();
        return JdbcInsert.ifAbsent(
                        template,
                        null,
                        """
                INSERT INTO approval_instance
                  (id, definition_id, app_code, flow_key, business_type, business_id, business_version,
                   content_hash, title, applicant_id, start_key, request_hash, status, revision)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 1)
                """,
                        id,
                        definition.id(),
                        definition.appCode(),
                        command.flowKey(),
                        business.type(),
                        business.id(),
                        business.version(),
                        business.contentHash(),
                        command.title(),
                        actor,
                        key,
                        digest)
                != 0;
    }

    public void insertSteps(String instanceId, List<Step> steps) {
        int order = 0;
        for (Step step : steps) {
            sql(
                            """
                    INSERT INTO approval_instance_step
                      (id, instance_id, step_key, step_order, step_name, rule_snapshot,
                       assignee_user_id, assignee_role_id, status, activated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CASE WHEN ? = 'PENDING' THEN now() END)
                    """,
                            step.id(),
                            instanceId,
                            step.rule().key(),
                            ++order,
                            step.rule().name(),
                            json(step.rule()),
                            step.assigneeUserId(),
                            step.assigneeRoleId(),
                            step.status().name(),
                            step.status().name())
                    .update();
        }
    }

    public void assignUser(String stepId, String userId) {
        sql(
                        "UPDATE approval_instance_step SET assignee_user_id = ?, assignee_role_id = NULL WHERE id = ?",
                        userId,
                        stepId)
                .update();
    }

    public void completeStep(String stepId, Status status, String actor) {
        sql("""
                UPDATE approval_instance_step SET status = ?, completed_at = now(), completed_by = ? WHERE id = ?
                """, status.name(), actor, stepId).update();
    }

    public void activateStep(String stepId) {
        sql("UPDATE approval_instance_step SET status = 'PENDING', activated_at = now() WHERE id = ?", stepId)
                .update();
    }

    public void cancelOpenSteps(String instanceId) {
        sql("""
                UPDATE approval_instance_step SET status = 'CANCELLED', completed_at = now()
                WHERE instance_id = ? AND status IN ('WAITING', 'PENDING')
                """, instanceId).update();
    }

    public void advanceInstance(String instanceId, Status status, boolean terminal) {
        sql("""
                UPDATE approval_instance SET status = ?, revision = revision + 1,
                  finished_at = CASE WHEN ? THEN now() ELSE NULL END WHERE id = ?
                """, status.name(), terminal, instanceId).update();
    }

    public void bindDeliveryTask(String instanceId, String taskId) {
        sql("UPDATE approval_instance SET delivery_task_id = ? WHERE id = ?", taskId, instanceId)
                .update();
    }

    public void markDelivered(String instanceId) {
        sql("UPDATE approval_instance SET delivered_at = now() WHERE id = ? AND delivered_at IS NULL", instanceId)
                .update();
    }

    public void appendAction(
            Instance result,
            String actor,
            String key,
            String digest,
            String action,
            String stepId,
            String principal,
            String reason,
            List<AssignmentChange> changes) {
        sql(
                        """
                INSERT INTO approval_action
                  (id, instance_id, step_id, action, actor_id, matched_principal, reason, changes_jsonb,
                   command_key, command_hash, result_revision, result_jsonb)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                        nextId(),
                        result.id(),
                        stepId,
                        action,
                        actor,
                        principal,
                        reason,
                        json(changes),
                        key,
                        digest,
                        result.revision(),
                        json(result))
                .update();
    }

    private Definition definition(ResultSet rs, int row) throws SQLException {
        return new Definition(
                rs.getString("id"),
                rs.getString("app_code"),
                rs.getString("flow_key"),
                rs.getInt("version"),
                rs.getLong("revision"),
                Status.valueOf(rs.getString("status")),
                read(rs.getString("spec_jsonb"), Spec.class));
    }

    public List<Definition> definitions(String app, int offset, int limit) {
        return sql("""
            SELECT * FROM approval_definition WHERE app_code = ?
            ORDER BY flow_key, version DESC LIMIT ? OFFSET ?
            """, app, limit, offset).query(this::definition).list();
    }

    public Optional<Definition> definition(String app, String id) {
        return sql("SELECT * FROM approval_definition WHERE app_code = ? AND id = ?", app, id)
                .query(this::definition)
                .optional();
    }

    public Optional<Definition> active(String app, String flow) {
        return sql(
                        "SELECT * FROM approval_definition WHERE app_code = ? AND flow_key = ? AND status = 'ACTIVE'",
                        app,
                        flow)
                .query(this::definition)
                .optional();
    }

    public int nextDefinitionVersion(String app, String flow) {
        return sql(
                        "SELECT COALESCE(MAX(version), 0) + 1 FROM approval_definition WHERE app_code = ? AND flow_key"
                                + " = ?",
                        app,
                        flow)
                .query(Integer.class)
                .single();
    }

    private Instant time(ResultSet rs, String column) throws SQLException {
        var timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private Record instance(ResultSet rs, int row) throws SQLException {
        var business = new Business(
                rs.getString("business_type"),
                rs.getString("business_id"),
                rs.getString("business_version"),
                rs.getString("content_hash"));
        var instance = new Instance(
                rs.getString("id"),
                rs.getString("app_code"),
                rs.getString("flow_key"),
                rs.getInt("version"),
                business,
                rs.getString("title"),
                rs.getString("applicant_id"),
                Status.valueOf(rs.getString("status")),
                rs.getLong("revision"),
                time(rs, "created_at"),
                time(rs, "finished_at"));
        return new Record(
                instance,
                rs.getString("definition_id"),
                rs.getString("request_hash"),
                rs.getString("delivery_task_id"),
                time(rs, "delivered_at"));
    }

    public Optional<Record> instance(String app, String id, boolean lock) {
        return sql(INSTANCES + " WHERE i.app_code = ? AND i.id = ?" + (lock ? " FOR UPDATE OF i" : ""), app, id)
                .query(this::instance)
                .optional();
    }

    public Optional<Record> byStartKey(String app, String key) {
        return sql(INSTANCES + " WHERE i.app_code = ? AND i.start_key = ?", app, key)
                .query(this::instance)
                .optional();
    }

    public List<Instance> instances(String app, String subject, boolean readAll, int offset, int limit) {
        return sql(INSTANCES + """
             WHERE i.app_code = ? AND (? OR i.applicant_id = ?)
             ORDER BY i.created_at DESC, i.id LIMIT ? OFFSET ?
            """, app, readAll, subject, limit, offset).query(this::instance).list().stream()
                .map(Record::instance)
                .toList();
    }

    public List<String> pendingIds(String app, String userId, List<String> roles, int offset, int limit) {
        return jdbc.sql("""
            SELECT i.id FROM approval_instance i JOIN approval_instance_step s ON s.instance_id = i.id
            WHERE i.app_code = :app AND s.status = 'PENDING'
              AND (s.assignee_user_id = :user OR s.assignee_role_id IN (:roles))
            ORDER BY s.activated_at, s.id LIMIT :limit OFFSET :offset
            """)
                .param("app", app)
                .param("user", userId)
                .param("roles", roles.isEmpty() ? List.of("") : roles)
                .param("limit", limit)
                .param("offset", offset)
                .query(String.class)
                .list();
    }

    private Step step(ResultSet rs, int row) throws SQLException {
        return new Step(
                rs.getString("id"),
                read(rs.getString("rule_snapshot"), Rule.class),
                rs.getString("assignee_user_id"),
                rs.getString("assignee_role_id"),
                Status.valueOf(rs.getString("status")),
                rs.getString("completed_by"),
                time(rs, "activated_at"),
                time(rs, "completed_at"));
    }

    public List<Step> steps(String id) {
        return sql("SELECT * FROM approval_instance_step WHERE instance_id = ? ORDER BY step_order", id)
                .query(this::step)
                .list();
    }

    public Optional<String> stepInstance(String app, String stepId) {
        return sql("""
            SELECT i.id FROM approval_instance i JOIN approval_instance_step s ON i.id = s.instance_id
            WHERE i.app_code = ? AND s.id = ?
            """, app, stepId).query(String.class).optional();
    }

    public Optional<Receipt> receipt(String id, String key) {
        return sql("SELECT * FROM approval_action WHERE instance_id = ? AND command_key = ?", id, key)
                .query((rs, row) -> new Receipt(
                        rs.getString("actor_id"),
                        rs.getString("command_hash"),
                        read(rs.getString("result_jsonb"), Instance.class)))
                .optional();
    }

    public List<Action> actions(String id) {
        return sql("SELECT * FROM approval_action WHERE instance_id = ? ORDER BY result_revision", id)
                .query((rs, row) -> new Action(
                        rs.getString("action"),
                        rs.getString("step_id"),
                        rs.getString("actor_id"),
                        rs.getString("matched_principal"),
                        rs.getString("reason"),
                        json.readValue(rs.getString("changes_jsonb"), new TypeReference<List<AssignmentChange>>() {}),
                        rs.getLong("result_revision"),
                        time(rs, "occurred_at")))
                .list();
    }

    /**
     * Stored approval instance row.
     *
     * @param instance approval instance
     * @param definitionId definition identifier
     * @param requestHash digest of the original start request
     * @param deliveryTaskId outcome delivery task identifier
     * @param deliveredAt outcome delivery time, or {@code null} while pending
     */
    public record Record(
            Instance instance, String definitionId, String requestHash, String deliveryTaskId, Instant deliveredAt) {}

    /**
     * Idempotent mutation receipt.
     *
     * @param actor actor user identifier
     * @param hash request digest
     * @param result resulting approval instance
     */
    public record Receipt(String actor, String hash, Instance result) {}
}
