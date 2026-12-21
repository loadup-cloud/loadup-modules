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
package io.github.loadup.modules.upms.client.command;

import io.github.loadup.commons.json.ToStringAsJson;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Command to update a role. */
public class RoleUpdateCommand {

    @NotNull() @Schema(description = "Resource identifier")
    private String id;

    @Size(max = 50) @Schema(description = "Role name")
    private String roleName;

    @Schema(description = "Parent id")
    private String parentId;

    /** Data scope: 1-All, 2-Custom, 3-Dept, 4-Dept and children, 5-Self only */
    @Schema(description = "Data scope")
    private Short dataScope;

    @Schema(description = "Display order; smaller values appear first")
    private Integer sortOrder;

    @Schema(description = "Current lifecycle status")
    private Short status;

    @Schema(description = "Permission ids")
    private List<String> permissionIds;

    @Schema(description = "Department ids")
    private List<String> departmentIds;

    @Schema(description = "Remark")
    private String remark;

    @Schema(description = "Updated by")
    private String updatedBy;

    @Schema(description = "Original Status from the role being edited")
    private Short expectedStatus;

    @Schema(description = "Original DataScope from the role being edited")
    private Short expectedDataScope;

    @Schema(description = "Original PermissionIds from the role being edited")
    private List<String> expectedPermissionIds;

    @Schema(description = "Original DepartmentIds from the role being edited")
    private List<String> expectedDepartmentIds;

    public RoleUpdateCommand(
            String id,
            String roleName,
            String parentId,
            Short dataScope,
            Integer sortOrder,
            Short status,
            List<String> permissionIds,
            List<String> departmentIds,
            Short expectedStatus,
            Short expectedDataScope,
            List<String> expectedPermissionIds,
            List<String> expectedDepartmentIds,
            String remark,
            String updatedBy) {
        this.id = id;
        this.roleName = roleName;
        this.parentId = parentId;
        this.dataScope = dataScope;
        this.sortOrder = sortOrder;
        this.status = status;
        this.permissionIds = permissionIds;
        this.departmentIds = departmentIds;
        this.expectedStatus = expectedStatus;
        this.expectedDataScope = expectedDataScope;
        this.expectedPermissionIds = expectedPermissionIds;
        this.expectedDepartmentIds = expectedDepartmentIds;
        this.remark = remark;
        this.updatedBy = updatedBy;
    }

    public RoleUpdateCommand() {}

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getRoleName() {
        return this.roleName;
    }

    public void setRoleName(String roleName) {
        this.roleName = roleName;
    }

    public String getParentId() {
        return this.parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public Short getDataScope() {
        return this.dataScope;
    }

    public void setDataScope(Short dataScope) {
        this.dataScope = dataScope;
    }

    public Integer getSortOrder() {
        return this.sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Short getStatus() {
        return this.status;
    }

    public void setStatus(Short status) {
        this.status = status;
    }

    public List<String> getPermissionIds() {
        return this.permissionIds;
    }

    public void setPermissionIds(List<String> permissionIds) {
        this.permissionIds = permissionIds;
    }

    public List<String> getDepartmentIds() {
        return this.departmentIds;
    }

    public void setDepartmentIds(List<String> departmentIds) {
        this.departmentIds = departmentIds;
    }

    public String getRemark() {
        return this.remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getUpdatedBy() {
        return this.updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Short getExpectedStatus() {
        return expectedStatus;
    }

    public void setExpectedStatus(Short value) {
        this.expectedStatus = value;
    }

    public Short getExpectedDataScope() {
        return expectedDataScope;
    }

    public void setExpectedDataScope(Short value) {
        this.expectedDataScope = value;
    }

    public List<String> getExpectedPermissionIds() {
        return expectedPermissionIds;
    }

    public void setExpectedPermissionIds(List<String> value) {
        this.expectedPermissionIds = value;
    }

    public List<String> getExpectedDepartmentIds() {
        return expectedDepartmentIds;
    }

    public void setExpectedDepartmentIds(List<String> value) {
        this.expectedDepartmentIds = value;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
