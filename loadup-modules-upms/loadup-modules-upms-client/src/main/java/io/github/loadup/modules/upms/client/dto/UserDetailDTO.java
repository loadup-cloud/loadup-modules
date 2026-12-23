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

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.commons.masking.MaskType;
import io.github.loadup.commons.masking.Masked;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Data transfer object describing a user account in detail. */
public class UserDetailDTO {

    @Schema(description = "Resource identifier")
    private String id;

    @Schema(description = "Username")
    private String username;

    @Schema(description = "Nickname")
    private String nickname;

    @Masked(MaskType.NAME)
    @Schema(description = "Real name")
    private String realName;

    @Schema(description = "Dept id")
    private String deptId;

    @Schema(description = "Dept name")
    private String deptName;

    @Masked(MaskType.EMAIL)
    @Schema(description = "Email")
    private String email;

    @Schema(description = "Email verified")
    private Boolean emailVerified;

    @Masked(MaskType.PHONE)
    @Schema(description = "Mobile")
    private String mobile;

    @Schema(description = "Mobile verified")
    private Boolean mobileVerified;

    @Schema(description = "Avatar")
    private String avatar;

    @Schema(description = "Gender")
    private Short gender;

    @Schema(description = "Birthday")
    private LocalDate birthday;

    @Schema(description = "Current lifecycle status")
    private Short status;

    @Schema(description = "False for both temporary and manual locks, independent of account enablement")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Boolean accountNonLocked;

    @Schema(description = "Whether this account currently qualifies for new role assignments")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private boolean canAssignRoles;

    @Schema(description = "Whether the account qualifies for new roles with status set to enabled")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private boolean canAssignRolesWhenEnabled;

    @Schema(description = "Time the current lock began in the application local time zone")
    private LocalDateTime lockedTime;

    @Schema(description = "Last login time")
    private LocalDateTime lastLoginTime;

    @Schema(description = "Last login ip")
    private String lastLoginIp;

    @Schema(description = "Roles")
    private List<RoleDTO> roles;

    @Schema(description = "Remark")
    private String remark;

    @Schema(description = "Creation time in the application local time zone")
    private LocalDateTime createdAt;

    @Schema(description = "Last update time in the application local time zone")
    private LocalDateTime updatedAt;

    public UserDetailDTO(
            String id,
            String username,
            String nickname,
            String realName,
            String deptId,
            String deptName,
            String email,
            Boolean emailVerified,
            String mobile,
            Boolean mobileVerified,
            String avatar,
            Short gender,
            LocalDate birthday,
            Short status,
            Boolean accountNonLocked,
            boolean canAssignRoles,
            boolean canAssignRolesWhenEnabled,
            LocalDateTime lockedTime,
            LocalDateTime lastLoginTime,
            String lastLoginIp,
            List<RoleDTO> roles,
            String remark,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        this.id = id;
        this.username = username;
        this.nickname = nickname;
        this.realName = realName;
        this.deptId = deptId;
        this.deptName = deptName;
        this.email = email;
        this.emailVerified = emailVerified;
        this.mobile = mobile;
        this.mobileVerified = mobileVerified;
        this.avatar = avatar;
        this.gender = gender;
        this.birthday = birthday;
        this.status = status;
        this.accountNonLocked = accountNonLocked;
        this.canAssignRoles = canAssignRoles;
        this.canAssignRolesWhenEnabled = canAssignRolesWhenEnabled;
        this.lockedTime = lockedTime;
        this.lastLoginTime = lastLoginTime;
        this.lastLoginIp = lastLoginIp;
        this.roles = roles;
        this.remark = remark;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UserDetailDTO() {}

    public static Builder builder() {
        return new Builder();
    }

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return this.username;
    }

    public void setUsername(String username) {
        this.username = username;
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

    public String getDeptName() {
        return this.deptName;
    }

    public void setDeptName(String deptName) {
        this.deptName = deptName;
    }

    public String getEmail() {
        return this.email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Boolean isEmailVerified() {
        return this.emailVerified;
    }

    public String getMobile() {
        return this.mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public Boolean isMobileVerified() {
        return this.mobileVerified;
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

    public boolean getCanAssignRoles() {
        return canAssignRoles;
    }

    public void setCanAssignRoles(boolean canAssignRoles) {
        this.canAssignRoles = canAssignRoles;
    }

    public boolean getCanAssignRolesWhenEnabled() {
        return canAssignRolesWhenEnabled;
    }

    public void setCanAssignRolesWhenEnabled(boolean canAssignRolesWhenEnabled) {
        this.canAssignRolesWhenEnabled = canAssignRolesWhenEnabled;
    }

    public Boolean getAccountNonLocked() {
        return accountNonLocked;
    }

    public void setAccountNonLocked(Boolean accountNonLocked) {
        this.accountNonLocked = accountNonLocked;
    }

    public LocalDateTime getLockedTime() {
        return lockedTime;
    }

    public void setLockedTime(LocalDateTime lockedTime) {
        this.lockedTime = lockedTime;
    }

    public LocalDateTime getLastLoginTime() {
        return this.lastLoginTime;
    }

    public void setLastLoginTime(LocalDateTime lastLoginTime) {
        this.lastLoginTime = lastLoginTime;
    }

    public String getLastLoginIp() {
        return this.lastLoginIp;
    }

    public void setLastLoginIp(String lastLoginIp) {
        this.lastLoginIp = lastLoginIp;
    }

    public List<RoleDTO> getRoles() {
        return this.roles;
    }

    public void setRoles(List<RoleDTO> roles) {
        this.roles = roles;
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

    public void setEmailVerified(Boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    public void setMobileVerified(Boolean mobileVerified) {
        this.mobileVerified = mobileVerified;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link UserDetailDTO}. */
    public static class Builder {
        private String id;
        private String username;
        private String nickname;
        private String realName;
        private String deptId;
        private String deptName;
        private String email;
        private Boolean emailVerified;
        private String mobile;
        private Boolean mobileVerified;
        private String avatar;
        private Short gender;
        private LocalDate birthday;
        private Short status;
        private Boolean accountNonLocked;
        private boolean canAssignRoles;
        private boolean canAssignRolesWhenEnabled;
        private LocalDateTime lockedTime;
        private LocalDateTime lastLoginTime;
        private String lastLoginIp;
        private List<RoleDTO> roles;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public Builder id(String id) {
            this.id = id;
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

        public Builder deptId(String deptId) {
            this.deptId = deptId;
            return this;
        }

        public Builder deptName(String deptName) {
            this.deptName = deptName;
            return this;
        }

        public Builder email(String email) {
            this.email = email;
            return this;
        }

        public Builder emailVerified(Boolean emailVerified) {
            this.emailVerified = emailVerified;
            return this;
        }

        public Builder mobile(String mobile) {
            this.mobile = mobile;
            return this;
        }

        public Builder mobileVerified(Boolean mobileVerified) {
            this.mobileVerified = mobileVerified;
            return this;
        }

        public Builder avatar(String avatar) {
            this.avatar = avatar;
            return this;
        }

        public Builder gender(Short gender) {
            this.gender = gender;
            return this;
        }

        public Builder birthday(LocalDate birthday) {
            this.birthday = birthday;
            return this;
        }

        public Builder status(Short status) {
            this.status = status;
            return this;
        }

        public Builder canAssignRoles(boolean canAssignRoles) {
            this.canAssignRoles = canAssignRoles;
            return this;
        }

        public Builder canAssignRolesWhenEnabled(boolean canAssignRolesWhenEnabled) {
            this.canAssignRolesWhenEnabled = canAssignRolesWhenEnabled;
            return this;
        }

        public Builder accountNonLocked(Boolean accountNonLocked) {
            this.accountNonLocked = accountNonLocked;
            return this;
        }

        public Builder lockedTime(LocalDateTime lockedTime) {
            this.lockedTime = lockedTime;
            return this;
        }

        public Builder lastLoginTime(LocalDateTime lastLoginTime) {
            this.lastLoginTime = lastLoginTime;
            return this;
        }

        public Builder lastLoginIp(String lastLoginIp) {
            this.lastLoginIp = lastLoginIp;
            return this;
        }

        public Builder roles(List<RoleDTO> roles) {
            this.roles = roles;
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

        public UserDetailDTO build() {
            return new UserDetailDTO(
                    this.id,
                    this.username,
                    this.nickname,
                    this.realName,
                    this.deptId,
                    this.deptName,
                    this.email,
                    this.emailVerified,
                    this.mobile,
                    this.mobileVerified,
                    this.avatar,
                    this.gender,
                    this.birthday,
                    this.status,
                    this.accountNonLocked,
                    this.canAssignRoles,
                    this.canAssignRolesWhenEnabled,
                    this.lockedTime,
                    this.lastLoginTime,
                    this.lastLoginIp,
                    this.roles,
                    this.remark,
                    this.createdAt,
                    this.updatedAt);
        }
    }
}
