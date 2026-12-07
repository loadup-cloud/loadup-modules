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
package io.github.loadup.modules.approval.client;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Value types of the approval workflow. */
public final class Approval {
    private Approval() {}

    /** How the approver of a step is chosen. */
    public enum Mode {
        USER,
        ROLE,
        SELECT_AT_START
    }

    /** Lifecycle state of definitions and instances. */
    public enum Status {
        DRAFT,
        ACTIVE,
        RETIRED,
        WAITING,
        PENDING,
        APPROVED,
        REJECTED,
        CANCELLED,
        WITHDRAWN
    }

    /** Decision made on an approval step. */
    public enum Decision {
        APPROVE,
        REJECT
    }

    /** Kind of directory principal used to resolve approvers. */
    public enum DirectoryType {
        USER,
        ROLE,
        DEPARTMENT
    }

    /**
     * Authenticated caller of an approval operation.
     *
     * <p>Constructed by a trusted authentication adapter, never deserialized from request data.
     *
     * @param subject caller subject
     * @param human whether the caller is a human principal
     * @param authorities granted authorities
     */
    public record Caller(String subject, boolean human, Set<String> authorities) {
        public Caller {
            authorities = Set.copyOf(authorities);
        }

        public boolean permits(String app, String action) {
            return authorities.contains("approval:" + app + ":" + action);
        }
    }

    /**
     * Eligible users, roles and departments for an approval step.
     *
     * @param users eligible user identifiers
     * @param roles eligible role identifiers
     * @param departments eligible department identifiers
     */
    @Schema(name = "ApprovalScope", description = "Eligible users, roles and departments for an approval step")
    public record Scope(Set<String> users, Set<String> roles, Set<String> departments) {
        public Scope {
            users = users == null ? Set.of() : Set.copyOf(users);
            roles = roles == null ? Set.of() : Set.copyOf(roles);
            departments = departments == null ? Set.of() : Set.copyOf(departments);
        }
    }

    /**
     * Assignment and eligibility policy for an approval step.
     *
     * @param key step key
     * @param name display name
     * @param mode how the approver is chosen
     * @param scope eligible principals
     * @param defaultUserId default approver user identifier
     * @param roleId target role identifier
     * @param allowOverride whether the assignment may be overridden
     */
    @Schema(name = "ApprovalRule", description = "Assignment and eligibility policy for an approval step")
    public record Rule(
            String key,
            String name,
            Mode mode,
            Scope scope,
            String defaultUserId,
            String roleId,
            boolean allowOverride) {}

    /**
     * Workflow policies and ordered approval steps.
     *
     * @param name display name
     * @param allowWithdraw whether the applicant may withdraw
     * @param excludeApplicant whether the applicant is excluded as an approver
     * @param distinctApprovers whether approvers must be distinct
     * @param steps ordered approval steps
     */
    @Schema(name = "ApprovalSpec", description = "Workflow policies and ordered approval steps")
    public record Spec(
            String name, boolean allowWithdraw, boolean excludeApplicant, boolean distinctApprovers, List<Rule> steps) {
        public Spec {
            steps = steps == null ? List.of() : List.copyOf(steps);
        }
    }

    /**
     * Versioned approval flow definition.
     *
     * @param id definition identifier
     * @param appCode owning application code
     * @param flowKey flow key
     * @param version published flow version number
     * @param revision current row revision used in the If-Match header
     * @param status definition status
     * @param spec workflow specification
     */
    @Schema(name = "ApprovalDefinition", description = "Versioned approval flow definition")
    public record Definition(
            String id,
            String appCode,
            String flowKey,

            @Schema(description = "Published flow version number")
            int version,

            @Schema(description = "Current row revision used in the If-Match header")
            long revision,

            Status status,
            Spec spec) {}

    /**
     * Reference to the business record and its submitted snapshot.
     *
     * @param type business type
     * @param id business identifier
     * @param version business version
     * @param contentHash digest of the submitted business snapshot
     */
    @Schema(name = "ApprovalBusiness", description = "Reference to the business record and its submitted snapshot")
    public record Business(
            String type,
            String id,
            String version,

            @Schema(description = "Digest of the submitted business snapshot")
            String contentHash) {}

    /**
     * Request to start an approval instance.
     *
     * @param flowKey flow key
     * @param expectedDefinitionVersion version read from the active definition before submitting
     * @param business reference to the business record
     * @param title request title
     * @param selectedApprovers selected user identifiers keyed by step key
     */
    @Schema(name = "ApprovalStart", description = "Request to start an approval instance")
    public record Start(
            String flowKey,

            @Schema(description = "Version read from the active definition before submitting")
            int expectedDefinitionVersion,

            Business business,
            String title,

            @Schema(description = "Selected user IDs keyed by step key")
            Map<String, String> selectedApprovers) {}

    /**
     * New assignee for one approval step.
     *
     * @param stepKey step key
     * @param assigneeId new assignee user identifier
     */
    @Schema(name = "ApprovalChange", description = "New assignee for one approval step")
    public record Change(String stepKey, String assigneeId) {}

    /**
     * Batch of approver changes and the reason for making them.
     *
     * @param changes assignment changes
     * @param reason reason for the reassignment
     */
    @Schema(name = "ApprovalReassign", description = "Batch of approver changes and the reason for making them")
    public record Reassign(List<Change> changes, String reason) {}

    /**
     * Decision for the active approval step.
     *
     * @param decision approval decision
     * @param comment decision comment, required when the decision is {@code REJECT}
     */
    @Schema(name = "ApprovalDecide", description = "Decision for the active approval step")
    public record Decide(
            Decision decision,

            @Schema(description = "Decision comment. Required when the decision is REJECT.")
            String comment) {}

    /**
     * Recorded change to a step assignment.
     *
     * @param stepKey step key
     * @param beforeUserId assignee user before the change
     * @param beforeRoleId assignee role before the change
     * @param afterUserId assignee user after the change
     * @param afterRoleId assignee role after the change
     */
    @Schema(name = "ApprovalAssignmentChange", description = "Recorded change to a step assignment")
    public record AssignmentChange(
            String stepKey, String beforeUserId, String beforeRoleId, String afterUserId, String afterRoleId) {}

    /**
     * Approval request tied to a specific flow definition version.
     *
     * @param id instance identifier
     * @param appCode owning application code
     * @param flowKey flow key
     * @param definitionVersion version of the flow definition used at creation
     * @param business reference to the business record
     * @param title request title
     * @param applicantId applicant user identifier
     * @param status instance status
     * @param revision current row revision used in the If-Match header
     * @param createdAt creation time
     * @param finishedAt finish time, or {@code null} while pending
     */
    @Schema(name = "ApprovalInstance", description = "Approval request tied to a specific flow definition version")
    public record Instance(
            String id,
            String appCode,
            String flowKey,

            @Schema(description = "Version of the flow definition used at creation")
            int definitionVersion,

            Business business,
            String title,
            String applicantId,
            Status status,

            @Schema(description = "Current row revision used in the If-Match header")
            long revision,

            Instant createdAt,
            Instant finishedAt) {}

    /**
     * Approval step with its current assignment and status.
     *
     * @param id step identifier
     * @param rule step rule
     * @param assigneeUserId assignee user identifier
     * @param assigneeRoleId assignee role identifier
     * @param status step status
     * @param completedBy principal that completed the step
     * @param activatedAt activation time
     * @param completedAt completion time, or {@code null} while active
     */
    @Schema(name = "ApprovalStep", description = "Approval step with its current assignment and status")
    public record Step(
            String id,
            Rule rule,
            String assigneeUserId,
            String assigneeRoleId,
            Status status,
            String completedBy,
            Instant activatedAt,
            Instant completedAt) {}

    /**
     * Recorded action in the approval history.
     *
     * @param action action name
     * @param stepId affected step identifier
     * @param actorId actor user identifier
     * @param matchedPrincipal principal that authorized the action
     * @param reason action reason
     * @param changes assignment changes made by the action
     * @param revision instance revision after the action
     * @param occurredAt action time
     */
    @Schema(name = "ApprovalAction", description = "Recorded action in the approval history")
    public record Action(
            String action,
            String stepId,
            String actorId,
            String matchedPrincipal,
            String reason,
            List<AssignmentChange> changes,
            long revision,
            Instant occurredAt) {}

    /**
     * Approval request details and actions available to the caller.
     *
     * @param instance approval instance
     * @param steps approval steps
     * @param actions recorded actions
     * @param canAdjust whether the caller may reassign approvers
     * @param canDecide whether the caller may decide the active step
     * @param canWithdraw whether the caller may withdraw the request
     * @param blocked whether the request is blocked
     * @param deliveryStatus outcome delivery status
     * @param userLabels display labels keyed by user identifier
     * @param roleLabels display labels keyed by role identifier
     */
    @Schema(name = "ApprovalDetail", description = "Approval request details and actions available to the caller")
    public record Detail(
            Instance instance,
            List<Step> steps,
            List<Action> actions,
            boolean canAdjust,
            boolean canDecide,
            boolean canWithdraw,
            boolean blocked,
            String deliveryStatus,
            Map<String, String> userLabels,
            Map<String, String> roleLabels) {}

    /**
     * Pending approval task and its request.
     *
     * @param instance approval instance
     * @param stepId active step identifier
     * @param stepName active step name
     */
    @Schema(name = "ApprovalTask", description = "Pending approval task and its request")
    public record Task(Instance instance, String stepId, String stepName) {}

    /**
     * Selectable directory entry.
     *
     * @param id directory identifier
     * @param label display label
     */
    @Schema(name = "ApprovalOption", description = "Selectable directory entry")
    public record Option(String id, String label) {}

    /**
     * Directory person.
     *
     * @param id user identifier
     * @param label display label
     * @param departmentId department identifier
     * @param roleIds role identifiers
     */
    public record Person(String id, String label, String departmentId, Set<String> roleIds) {
        public Person {
            roleIds = Set.copyOf(roleIds);
        }
    }

    /**
     * Outcome event published when an approval instance finishes.
     *
     * @param schemaVersion payload schema version
     * @param eventId event identifier
     * @param instanceId approval instance identifier
     * @param appCode owning application code
     * @param flowKey flow key
     * @param definitionVersion flow definition version
     * @param business reference to the business record
     * @param outcome final instance status
     * @param finishedAt finish time
     */
    public record Outcome(
            int schemaVersion,
            String eventId,
            String instanceId,
            String appCode,
            String flowKey,
            int definitionVersion,
            Business business,
            Status outcome,
            Instant finishedAt) {}
}
