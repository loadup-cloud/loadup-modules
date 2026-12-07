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
package io.github.loadup.modules.transfer.client.query;

import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.transfer.client.enums.TransferKind;
import io.github.loadup.modules.transfer.client.enums.TransferStatus;
import io.github.loadup.modules.transfer.client.error.TransferResultCodeEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Paged query for transfer tasks.
 *
 * @param ownerId owner user identifier
 * @param kind filter by import or export
 * @param status filter by current task status
 * @param page page number, starting at 1
 * @param size page size, at most 100
 */
public record TransferTaskPageQuery(
        @Schema(description = "Owner user identifier") String ownerId,
        @Schema(description = "Filter by import or export") TransferKind kind,

        @Schema(description = "Filter by current task status")
        TransferStatus status,

        @Schema(description = "Page number, starting at 1", minimum = "1", defaultValue = "1") @Min(1) Integer page,

        @Schema(
                description = "Page size; list queries allow at most 100",
                minimum = "1",
                maximum = "100",
                defaultValue = "20")
        @Min(1) @Max(100) Integer size) {
    public TransferTaskPageQuery {
        var pagination = PageQuery.normalized(page, size, TransferResultCodeEnum.INVALID_PAGE);
        page = pagination.page();
        size = pagination.size();
    }

    public TransferTaskPageQuery(String ownerId, Integer page, Integer size) {
        this(ownerId, null, null, page, size);
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
