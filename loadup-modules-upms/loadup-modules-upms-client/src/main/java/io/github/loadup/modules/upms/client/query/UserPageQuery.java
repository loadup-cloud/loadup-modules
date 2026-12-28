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
import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.json.DiagnosticHidden;
import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

/** Paged query for users. */
public record UserPageQuery(
        @Schema(description = "Literal substring of username, nickname or real name") @DiagnosticHidden
        String keyword,

        @Schema(description = "Literal username substring") String username,

        @Schema(description = "Literal nickname substring") String nickname,

        @Schema(description = "Literal real name substring") @DiagnosticHidden
        String realName,

        @Schema(description = "Exact email") @DiagnosticHidden
        String email,

        @Schema(description = "Exact mobile") @DiagnosticHidden
        String mobile,

        @Schema(description = "Exact department ID") String deptId,

        @Schema(description = "Account status: 0 disabled, 1 enabled, 2 temporarily locked") @Min(0) @Max(2) Short status,

        // Pagination
        @Min(1) @Schema(description = "Page number, starting at 1", minimum = "1", defaultValue = "1")
        Integer page,

        @Min(1) @Max(100) @Schema(description = "Page size", minimum = "1", maximum = "100", defaultValue = "20")
        Integer size,

        @Pattern(regexp = "createdAt|username|nickname|id") @Schema(
                description = "Whitelisted sort field",
                allowableValues = {"createdAt", "username", "nickname", "id"})
        String sortBy,

        @Pattern(regexp = "(?i)ASC|DESC")
        @Schema(
                description = "Sort direction",
                allowableValues = {"ASC", "DESC"})
        String sortOrder) {
    public UserPageQuery {
        page = page == null ? 1 : page;
        size = size == null ? 20 : size;
        sortBy = sortBy == null ? "createdAt" : sortBy;
        sortOrder = sortOrder == null ? "DESC" : sortOrder;
    }

    public static Builder builder() {
        return new Builder();
    }

    public PageQuery pagination() {
        return PageQuery.normalized(page, size, CommonResultCodeEnum.PARAM_ILLEGAL);
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link UserPageQuery}. */
    public static class Builder {
        private String keyword;
        private String username;
        private String nickname;
        private String realName;
        private String email;
        private String mobile;
        private String deptId;
        private Short status;

        private Integer page;

        private Integer size;

        private String sortBy;

        private String sortOrder;

        public Builder keyword(String keyword) {
            this.keyword = keyword;
            return this;
        }

        public Builder username(String username) {
            this.username = username;
            return this;
        }

        public Builder nickname(String nickname) {
            this.nickname = nickname;
            return this;
        }

        public Builder realName(String realName) {
            this.realName = realName;
            return this;
        }

        public Builder email(String email) {
            this.email = email;
            return this;
        }

        public Builder mobile(String mobile) {
            this.mobile = mobile;
            return this;
        }

        public Builder deptId(String deptId) {
            this.deptId = deptId;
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

        public UserPageQuery build() {
            return new UserPageQuery(
                    this.keyword,
                    this.username,
                    this.nickname,
                    this.realName,
                    this.email,
                    this.mobile,
                    this.deptId,
                    this.status,
                    this.page,
                    this.size,
                    this.sortBy,
                    this.sortOrder);
        }
    }
}
