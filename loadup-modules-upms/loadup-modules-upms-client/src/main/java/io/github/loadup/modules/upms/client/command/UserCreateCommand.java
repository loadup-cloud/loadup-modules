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

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.upms.client.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** Command to create a user. */
public class UserCreateCommand {

    @NotBlank() @Size(min = 3, max = 30) @Pattern(regexp = "^[a-zA-Z0-9_]+$") @Schema(description = "Username")
    private String username;

    @NotBlank() @Schema(description = "Password, supplied only in requests", accessMode = Schema.AccessMode.WRITE_ONLY)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @ValidPassword
    private String password;

    @NotBlank() @Size(max = 50) @Schema(description = "Nickname")
    private String nickname;

    @Size(max = 50) @Schema(description = "Real name")
    private String realName;

    @Schema(description = "Dept id")
    private String deptId;

    @Email() @Schema(description = "Email")
    private String email;

    @Pattern(regexp = "^1[3-9]\\d{9}$") @Schema(description = "Mobile")
    private String mobile;

    @Schema(description = "Avatar")
    private String avatar;

    @Schema(description = "Gender")
    private Short gender; // 0-Unknown, 1-Male, 2-Female

    @Schema(description = "Birthday")
    private LocalDate birthday;

    @Schema(description = "Current lifecycle status")
    private Short status; // 1-Normal, 0-Disabled

    @Schema(description = "Enabled roles to assign to an active account")
    private List<String> roleIds;

    @Schema(description = "Remark")
    private String remark;

    @Schema(description = "Created by")
    private String createdBy;

    public UserCreateCommand(
            String username,
            String password,
            String nickname,
            String realName,
            String deptId,
            String email,
            String mobile,
            String avatar,
            Short gender,
            LocalDate birthday,
            Short status,
            List<String> roleIds,
            String remark,
            String createdBy) {
        this.username = username;
        this.password = password;
        this.nickname = nickname;
        this.realName = realName;
        this.deptId = deptId;
        this.email = email;
        this.mobile = mobile;
        this.avatar = avatar;
        this.gender = gender;
        this.birthday = birthday;
        this.status = status;
        this.roleIds = roleIds;
        this.remark = remark;
        this.createdBy = createdBy;
    }

    public UserCreateCommand() {}

    public String getUsername() {
        return this.username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return this.password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getNickname() {
        return this.nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getRealName() {
        return this.realName;
    }

    public void setRealName(String realName) {
        this.realName = realName;
    }

    public String getDeptId() {
        return this.deptId;
    }

    public void setDeptId(String deptId) {
        this.deptId = deptId;
    }

    public String getEmail() {
        return this.email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getMobile() {
        return this.mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public String getAvatar() {
        return this.avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public Short getGender() {
        return this.gender;
    }

    public void setGender(Short gender) {
        this.gender = gender;
    }

    public LocalDate getBirthday() {
        return this.birthday;
    }

    public void setBirthday(LocalDate birthday) {
        this.birthday = birthday;
    }

    public Short getStatus() {
        return this.status;
    }

    public void setStatus(Short status) {
        this.status = status;
    }

    public List<String> getRoleIds() {
        return this.roleIds;
    }

    public void setRoleIds(List<String> roleIds) {
        this.roleIds = roleIds;
    }

    public String getRemark() {
        return this.remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getCreatedBy() {
        return this.createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
