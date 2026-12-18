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
package io.github.loadup.modules.upms.domain.valueobject;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;

/** Lifecycle status values for a user account. */
public class UserStatus {

    public static final short NORMAL = 1;
    public static final short DISABLED = 0;
    public static final short LOCKED = 2;

    private short status;

    private String description;

    public UserStatus(short status, String description) {
        this.status = status;
        this.description = description;
    }

    public UserStatus() {}

    public static UserStatus normal() {
        return new UserStatus(NORMAL, "正常");
    }

    public static UserStatus disabled() {
        return new UserStatus(DISABLED, "停用");
    }

    public static UserStatus locked() {
        return new UserStatus(LOCKED, "锁定");
    }

    public static UserStatus of(short status) {
        return switch (status) {
            case NORMAL -> normal();
            case DISABLED -> disabled();
            case LOCKED -> locked();
            default -> throw new CommonException(UpmsResultCodeEnum.INVALID_USER_STATUS);
        };
    }

    public boolean isNormal() {
        return status == NORMAL;
    }

    public boolean isDisabled() {
        return status == DISABLED;
    }

    public boolean isLocked() {
        return status == LOCKED;
    }

    public void setStatus(short status) {
        this.status = status;
    }

    public String getDescription() {
        return this.description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }
}
