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
package io.github.loadup.modules.upms.client.query;

import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

/** Paged query for roles. */
public record RolePageQuery(
        @Schema(description = "Role name") String roleName,

        @Schema(description = "Role code") String roleCode,

        @Schema(description = "Parent id") String parentId,

        @Schema(description = "Current lifecycle status") Short status,

        // Pagination
        @Min(1) @Schema(description = "Page number, starting at 1", minimum = "1", defaultValue = "1")
        Integer page,

        @Min(1) @Max(100) @Schema(description = "Page size", minimum = "1", maximum = "100", defaultValue = "20")
        Integer size,

        @Pattern(regexp = "sortOrder|roleName|roleCode") @Schema(
                description = "Whitelisted sort field",
                allowableValues = {"sortOrder", "roleName", "roleCode"})
        String sortBy,

        @Pattern(regexp = "(?i)ASC|DESC")
        @Schema(
                description = "Sort direction",
                allowableValues = {"ASC", "DESC"})
        String sortOrder) {
    public RolePageQuery {
        page = page == null ? 1 : page;
        size = size == null ? 20 : size;
        sortBy = sortBy == null ? "sortOrder" : sortBy;
        sortOrder = sortOrder == null ? "ASC" : sortOrder;
    }

    public static Builder builder() {
        return new Builder();
    }

    public PageQuery pagination() {
        return PageQuery.normalized(page, size, UpmsResultCodeEnum.INVALID_PAGE);
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link RolePageQuery}. */
    public static class Builder {
        private String roleName;
        private String roleCode;
        private String parentId;
        private Short status;

        private Integer page;

        private Integer size;

        private String sortBy;

        private String sortOrder;

        public Builder roleName(String roleName) {
            this.roleName = roleName;
            return this;
        }

        public Builder roleCode(String roleCode) {
            this.roleCode = roleCode;
            return this;
        }

        public Builder parentId(String parentId) {
            this.parentId = parentId;
            return this;
        }

        public Builder status(Short status) {
            this.status = status;
            return this;
        }

        public Builder page(Integer page) {
            this.page = page;
            return this;
        }

        public Builder size(Integer size) {
            this.size = size;
            return this;
        }

        public Builder sortBy(String sortBy) {
            this.sortBy = sortBy;
            return this;
        }

        public Builder sortOrder(String sortOrder) {
            this.sortOrder = sortOrder;
            return this;
        }

        public RolePageQuery build() {
            return new RolePageQuery(
                    this.roleName,
                    this.roleCode,
                    this.parentId,
                    this.status,
                    this.page,
                    this.size,
                    this.sortBy,
                    this.sortOrder);
        }
    }
}
