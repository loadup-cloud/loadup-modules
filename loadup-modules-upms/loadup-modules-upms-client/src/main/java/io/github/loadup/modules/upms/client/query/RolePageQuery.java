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
public class RolePageQuery {

    @Schema(description = "Role name")
    private String roleName;

    @Schema(description = "Role code")
    private String roleCode;

    @Schema(description = "Parent id")
    private String parentId;

    @Schema(description = "Current lifecycle status")
    private Short status;

    @Schema(description = "Deleted")
    private Boolean deleted;

    // Pagination
    @Min(1) @Schema(description = "Page number, starting at 1", minimum = "1", defaultValue = "1")
    private Integer page = 1;

    @Min(1) @Max(100) @Schema(description = "Page size", minimum = "1", maximum = "100", defaultValue = "20")
    private Integer size = 20;

    @Pattern(regexp = "sortOrder|roleName|roleCode") @Schema(
            description = "Whitelisted sort field",
            allowableValues = {"sortOrder", "roleName", "roleCode"})
    private String sortBy = "sortOrder";

    @Pattern(regexp = "(?i)ASC|DESC")
    @Schema(
            description = "Sort direction",
            allowableValues = {"ASC", "DESC"})
    private String sortOrder = "ASC";

    public RolePageQuery(
            String roleName,
            String roleCode,
            String parentId,
            Short status,
            Boolean deleted,
            @Min(1) Integer page,
            @Min(1) @Max(100) Integer size,
            String sortBy,
            String sortOrder) {
        this.roleName = roleName;
        this.roleCode = roleCode;
        this.parentId = parentId;
        this.status = status;
        this.deleted = deleted;
        this.page = page;
        this.size = size;
        this.sortBy = sortBy;
        this.sortOrder = sortOrder;
    }

    public RolePageQuery() {}

    public static Builder builder() {
        return new Builder();
    }

    public String getRoleName() {
        return this.roleName;
    }

    public void setRoleName(String roleName) {
        this.roleName = roleName;
    }

    public String getRoleCode() {
        return this.roleCode;
    }

    public void setRoleCode(String roleCode) {
        this.roleCode = roleCode;
    }

    public String getParentId() {
        return this.parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public Short getStatus() {
        return this.status;
    }

    public void setStatus(Short status) {
        this.status = status;
    }

    public Boolean isDeleted() {
        return this.deleted;
    }

    public Integer getPage() {
        return this.page;
    }

    public void setPage(Integer page) {
        this.page = page;
    }

    public Integer getSize() {
        return this.size;
    }

    public void setSize(Integer size) {
        this.size = size;
    }

    public String getSortBy() {
        return this.sortBy;
    }

    public void setSortBy(String sortBy) {
        this.sortBy = sortBy;
    }

    public String getSortOrder() {
        return this.sortOrder;
    }

    public void setSortOrder(String sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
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
        private Boolean deleted;

        @Min(1) private Integer page = 1;

        @Min(1) @Max(100) private Integer size = 20;

        private String sortBy = "sortOrder";

        private String sortOrder = "ASC";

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

        public Builder deleted(Boolean deleted) {
            this.deleted = deleted;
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
                    this.deleted,
                    this.page,
                    this.size,
                    this.sortBy,
                    this.sortOrder);
        }
    }
}
