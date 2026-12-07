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
package io.github.loadup.modules.upms.client.dto;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

/** Data transfer object describing a department. */
public class DepartmentDTO {

    @Schema(description = "Resource identifier")
    private String id;

    @Schema(description = "Parent id")
    private String parentId;

    @Schema(description = "Dept name")
    private String deptName;

    @Schema(description = "Dept code")
    private String deptCode;

    @Schema(description = "Dept level")
    private Integer deptLevel;

    @Schema(description = "Display order; smaller values appear first")
    private Integer sortOrder;

    @Schema(description = "Leader user id")
    private String leaderUserId;

    @Schema(description = "Leader user name")
    private String leaderUserName;

    @Schema(description = "Mobile")
    private String mobile;

    @Schema(description = "Email")
    private String email;

    @Schema(description = "Current lifecycle status")
    private Short status;

    @Schema(description = "Children")
    private List<DepartmentDTO> children;

    @Schema(description = "Remark")
    private String remark;

    @Schema(description = "Creation time in the application local time zone")
    private LocalDateTime createdAt;

    @Schema(description = "Last update time in the application local time zone")
    private LocalDateTime updatedAt;

    public DepartmentDTO(
            String id,
            String parentId,
            String deptName,
            String deptCode,
            Integer deptLevel,
            Integer sortOrder,
            String leaderUserId,
            String leaderUserName,
            String mobile,
            String email,
            Short status,
            List<DepartmentDTO> children,
            String remark,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        this.id = id;
        this.parentId = parentId;
        this.deptName = deptName;
        this.deptCode = deptCode;
        this.deptLevel = deptLevel;
        this.sortOrder = sortOrder;
        this.leaderUserId = leaderUserId;
        this.leaderUserName = leaderUserName;
        this.mobile = mobile;
        this.email = email;
        this.status = status;
        this.children = children;
        this.remark = remark;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public DepartmentDTO() {}

    public static Builder builder() {
        return new Builder();
    }

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getParentId() {
        return this.parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public String getDeptName() {
        return this.deptName;
    }

    public void setDeptName(String deptName) {
        this.deptName = deptName;
    }

    public String getDeptCode() {
        return this.deptCode;
    }

    public void setDeptCode(String deptCode) {
        this.deptCode = deptCode;
    }

    public Integer getDeptLevel() {
        return this.deptLevel;
    }

    public void setDeptLevel(Integer deptLevel) {
        this.deptLevel = deptLevel;
    }

    public Integer getSortOrder() {
        return this.sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public String getLeaderUserId() {
        return this.leaderUserId;
    }

    public void setLeaderUserId(String leaderUserId) {
        this.leaderUserId = leaderUserId;
    }

    public String getLeaderUserName() {
        return this.leaderUserName;
    }

    public void setLeaderUserName(String leaderUserName) {
        this.leaderUserName = leaderUserName;
    }

    public String getMobile() {
        return this.mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public String getEmail() {
        return this.email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Short getStatus() {
        return this.status;
    }

    public void setStatus(Short status) {
        this.status = status;
    }

    public List<DepartmentDTO> getChildren() {
        return this.children;
    }

    public void setChildren(List<DepartmentDTO> children) {
        this.children = children;
    }

    public String getRemark() {
        return this.remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public LocalDateTime getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return this.updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link DepartmentDTO}. */
    public static class Builder {
        private String id;
        private String parentId;
        private String deptName;
        private String deptCode;
        private Integer deptLevel;
        private Integer sortOrder;
        private String leaderUserId;
        private String leaderUserName;
        private String mobile;
        private String email;
        private Short status;
        private List<DepartmentDTO> children;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder parentId(String parentId) {
            this.parentId = parentId;
            return this;
        }

        public Builder deptName(String deptName) {
            this.deptName = deptName;
            return this;
        }

        public Builder deptCode(String deptCode) {
            this.deptCode = deptCode;
            return this;
        }

        public Builder deptLevel(Integer deptLevel) {
            this.deptLevel = deptLevel;
            return this;
        }

        public Builder sortOrder(Integer sortOrder) {
            this.sortOrder = sortOrder;
            return this;
        }

        public Builder leaderUserId(String leaderUserId) {
            this.leaderUserId = leaderUserId;
            return this;
        }

        public Builder leaderUserName(String leaderUserName) {
            this.leaderUserName = leaderUserName;
            return this;
        }

        public Builder mobile(String mobile) {
            this.mobile = mobile;
            return this;
        }

        public Builder email(String email) {
            this.email = email;
            return this;
        }

        public Builder status(Short status) {
            this.status = status;
            return this;
        }

        public Builder children(List<DepartmentDTO> children) {
            this.children = children;
            return this;
        }

        public Builder remark(String remark) {
            this.remark = remark;
            return this;
        }

        public Builder createdAt(LocalDateTime createdAt) {
            this.createdAt = createdAt;
            return this;
        }

        public Builder updatedAt(LocalDateTime updatedAt) {
            this.updatedAt = updatedAt;
            return this;
        }

        public DepartmentDTO build() {
            return new DepartmentDTO(
                    this.id,
                    this.parentId,
                    this.deptName,
                    this.deptCode,
                    this.deptLevel,
                    this.sortOrder,
                    this.leaderUserId,
                    this.leaderUserName,
                    this.mobile,
                    this.email,
                    this.status,
                    this.children,
                    this.remark,
                    this.createdAt,
                    this.updatedAt);
        }
    }
}
