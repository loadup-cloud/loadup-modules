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
package io.github.loadup.modules.gotone.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Client-facing types for the Gotone notification service. */
public final class Gotone {
    private Gotone() {}

    /** Delivery channels supported by Gotone. */
    public enum Channel {
        SMS,
        EMAIL,
        PUSH,
        IN_APP,
        WEBHOOK
    }

    /**
     * Recipient address and optional push delivery identifiers.
     *
     * @param address channel-specific address
     * @param platform push platform
     * @param appId push application id
     * @param accountCode push account that issued the registration token
     */
    @Schema(name = "GotoneTarget", description = "Recipient address and optional push delivery identifiers")
    public record Target(
            @Schema(description = "Channel-specific address, such as an email address, push token or inbox user ID")
            String address,

            String platform,
            String appId,

            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(
                    description = "Push account that issued the registration token. Optional if platform and app ID"
                            + " match a single enabled account.")
            String accountCode) {
        public Target(String address, String platform, String appId) {
            this(address, platform, appId, null);
        }

        public static Target address(String address) {
            return new Target(address, null, null);
        }
    }

    /**
     * Request for asynchronous notification delivery.
     *
     * @param serviceCode notification service code
     * @param requestKey idempotency key unique to the calling source
     * @param parameters values keyed by route template parameter names
     * @param recipientsByChannel recipients per enabled channel
     * @param expiresAt delivery deadline
     */
    @Schema(name = "GotoneSubmit", description = "Request for asynchronous notification delivery")
    public record Submit(
            String serviceCode,

            @Schema(description = "Idempotency key unique to the calling source")
            String requestKey,

            @Schema(description = "Values keyed by the published route template parameter names")
            Map<String, String> parameters,

            @Schema(description = "Recipients for each configured channel that requires caller-supplied recipients")
            Map<Channel, List<Target>> recipientsByChannel,

            @Schema(description = "Delivery deadline. Defaults to 24 hours after acceptance.")
            Instant expiresAt) {}

    /**
     * Receipt for an accepted notification request.
     *
     * @param requestId notification request id
     * @param serviceCode notification service code
     * @param revision published route revision used to plan deliveries
     * @param acceptedAt acceptance time
     * @param targetCount number of planned targets
     */
    @Schema(name = "GotoneReceipt", description = "Receipt for an accepted notification request")
    public record Receipt(
            String requestId,
            String serviceCode,

            @Schema(description = "Published route revision used to plan the deliveries")
            int revision,

            Instant acceptedAt,
            int targetCount) {}

    /**
     * Result and timestamps of one delivery attempt.
     *
     * @param number attempt number
     * @param accountCode provider account code
     * @param configVersion provider account configuration version
     * @param status attempt status
     * @param reason failure reason, if any
     * @param remoteId provider-side identifier
     * @param startedAt attempt start time
     * @param finishedAt attempt finish time
     */
    @Schema(name = "GotoneAttempt", description = "Result and timestamps of one delivery attempt")
    public record Attempt(
            int number,
            String accountCode,
            Integer configVersion,
            String status,
            String reason,
            String remoteId,
            Instant startedAt,
            Instant finishedAt) {}

    /**
     * Channel delivery status and attempt history for a target.
     *
     * @param id delivery id
     * @param channel delivery channel
     * @param target delivery target
     * @param status delivery status
     * @param attempts attempt history
     */
    @Schema(name = "GotoneDelivery", description = "Channel delivery status and attempt history for a target")
    public record Delivery(String id, Channel channel, String target, String status, List<Attempt> attempts) {}

    /**
     * Accepted notification request and its deliveries.
     *
     * @param receipt request receipt
     * @param deliveries channel deliveries
     */
    @Schema(name = "GotoneRequest", description = "Accepted notification request and its deliveries")
    public record Request(Receipt receipt, List<Delivery> deliveries) {}

    /**
     * Channel-specific template fields.
     *
     * @param channel delivery channel
     * @param fields template field values
     */
    @Schema(name = "GotoneTemplate", description = "Channel-specific template fields")
    public record Template(Channel channel, Map<String, String> fields) {}

    /**
     * Versioned notification service configuration and channel templates.
     *
     * @param serviceCode notification service code
     * @param name route name
     * @param description route description
     * @param enabled whether the route is enabled
     * @param version current configuration version
     * @param requiredParameters parameters callers must supply
     * @param channels channel template configuration
     */
    @Schema(name = "GotoneRoute", description = "Versioned notification service configuration and channel templates")
    public record Route(
            String serviceCode,
            String name,
            String description,
            boolean enabled,

            @Schema(description = "Current configuration version. Use zero for the first publication.")
            int version,

            List<String> requiredParameters,
            List<Template> channels) {}

    /**
     * Versioned delivery provider configuration.
     *
     * @param accountCode provider account code
     * @param channel delivery channel
     * @param adapter provider adapter name
     * @param enabled whether the account is enabled
     * @param priority priority order relative to other accounts
     * @param secretRef reference to stored provider credentials
     * @param connectTimeoutMs connect timeout in milliseconds
     * @param requestTimeoutMs request timeout in milliseconds
     * @param version current configuration version
     * @param settings provider-specific settings
     */
    @Schema(name = "GotoneAccount", description = "Versioned delivery provider configuration")
    public record Account(
            String accountCode,
            Channel channel,
            String adapter,
            boolean enabled,
            int priority,

            @Schema(description = "Reference to stored provider credentials")
            String secretRef,

            int connectTimeoutMs,
            int requestTimeoutMs,

            @Schema(description = "Current configuration version. Use zero to create an account.")
            int version,

            Map<String, String> settings) {}

    /**
     * Provider template binding for a published SMS route revision.
     *
     * @param serviceCode notification service code
     * @param revision published route revision
     * @param accountCode provider account code
     * @param remoteTemplateId provider template id
     * @param remoteSignature provider signature
     * @param variableMapping template variable mapping
     */
    @Schema(name = "GotoneSmsBinding", description = "Provider template binding for a published SMS route revision")
    public record SmsBinding(
            String serviceCode,
            int revision,
            String accountCode,
            String remoteTemplateId,
            String remoteSignature,
            Map<String, String> variableMapping) {}

    /**
     * Request to retry a confirmed delivery failure.
     *
     * @param deliveryId delivery id
     * @param reason retry reason
     */
    @Schema(name = "GotoneRetry", description = "Request to retry a confirmed delivery failure")
    public record Retry(String deliveryId, String reason) {}

    /**
     * Recorded provider outcome for a delivery with uncertain status.
     *
     * @param deliveryId delivery id
     * @param accepted whether the provider confirmed acceptance
     * @param reason resolution reason
     */
    @Schema(name = "GotoneResolution", description = "Recorded provider outcome for a delivery with uncertain status")
    public record Resolution(
            String deliveryId,

            @Schema(description = "Whether the provider confirmed acceptance of the delivery")
            Boolean accepted,

            String reason) {}
}
