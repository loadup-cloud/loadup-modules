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
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Command to update a user. */
public class UserUpdateCommand {

    @Schema(description = "Updated by")
    private String updatedBy;

    @Schema(description = "Remark")
    private String remark;

    @Schema(description = "Optional direct roles observed before editing, checked when replacing roles")
    private List<String> expectedRoleIds;

    @Schema(description = "Direct roles to keep. Omit to preserve memberships, send an empty list to revoke all")
    private List<String> roleIds;

    @Schema(description = "Current lifecycle status")
    private Short status; // 1-Normal, 0-Disabled

    @Schema(description = "Birthday")
    private LocalDate birthday;

    @Schema(description = "Gender")
    private Short gender; // 0-Unknown, 1-Male, 2-Female

    @Schema(description = "Avatar")
    private String avatar;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$") @Schema(description = "Mobile; omit or send null to keep, send an empty string to clear")
    private String mobile;

    @Email() @Schema(description = "Email; omit or send null to keep, send an empty string to clear")
    private String email;

    @Schema(description = "Active department ID, omit to keep the current department")
    private String deptId;

    @Size(max = 50) @Schema(description = "Real name; omit or send null to keep, send an empty string to clear")
    private String realName;

    @Size(max = 50) @Schema(description = "Nickname")
    private String nickname;

    @NotNull() @Schema(description = "Resource identifier")
    private String id;

    public UserUpdateCommand(
            String updatedBy,
            String remark,
            List<String> roleIds,
            List<String> expectedRoleIds,
            Short status,
            LocalDate birthday,
            Short gender,
            String avatar,
            String mobile,
            String email,
            String deptId,
            String realName,
            String nickname,
            String id) {
        this.updatedBy = updatedBy;
        this.remark = remark;
        this.roleIds = roleIds;
        this.expectedRoleIds = expectedRoleIds;
        this.status = status;
        this.birthday = birthday;
        this.gender = gender;
        this.avatar = avatar;
        this.mobile = mobile;
        this.email = email;
        this.deptId = deptId;
        this.realName = realName;
        this.nickname = nickname;
        this.id = id;
    }

    public UserUpdateCommand() {}

    public String getUpdatedBy() {
        return this.updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public String getRemark() {
        return this.remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public List<String> getExpectedRoleIds() {
        return expectedRoleIds;
    }

    public void setExpectedRoleIds(List<String> value) {
        expectedRoleIds = value;
    }

    public List<String> getRoleIds() {
        return this.roleIds;
    }

    public void setRoleIds(List<String> roleIds) {
        this.roleIds = roleIds;
    }

    public Short getStatus() {
        return this.status;
    }

    public void setStatus(Short status) {
        this.status = status;
    }

    public LocalDate getBirthday() {
        return this.birthday;
    }

    public void setBirthday(LocalDate birthday) {
        this.birthday = birthday;
    }

    public Short getGender() {
        return this.gender;
    }

    public void setGender(Short gender) {
        this.gender = gender;
    }

    public String getAvatar() {
        return this.avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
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

    public String getDeptId() {
        return this.deptId;
    }

    public void setDeptId(String deptId) {
        this.deptId = deptId;
    }

    public String getRealName() {
        return this.realName;
    }

    public void setRealName(String realName) {
        this.realName = realName;
    }

    public String getNickname() {
        return this.nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
