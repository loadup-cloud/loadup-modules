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
package io.github.loadup.modules.upms.app.strategy.oauth;

import io.github.loadup.commons.json.ToStringAsJson;
import java.io.Serial;
import java.io.Serializable;

/** User profile returned by an OAuth provider. */
public class OAuthUserInfo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String openId;

    private String unionId;

    private String nickname;

    private String avatar;

    private String email;

    private String mobile;
    private boolean emailVerified;
    private boolean mobileVerified;

    public OAuthUserInfo(String openId, String unionId, String nickname, String avatar, String email, String mobile) {
        this.openId = openId;
        this.unionId = unionId;
        this.nickname = nickname;
        this.avatar = avatar;
        this.email = email;
        this.mobile = mobile;
    }

    public OAuthUserInfo() {}

    public static Builder builder() {
        return new Builder();
    }

    public String getOpenId() {
        return this.openId;
    }

    public void setOpenId(String openId) {
        this.openId = openId;
    }

    public String getUnionId() {
        return this.unionId;
    }

    public void setUnionId(String unionId) {
        this.unionId = unionId;
    }

    public String getNickname() {
        return this.nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getAvatar() {
        return this.avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public String getEmail() {
        return this.email;
    }

    public void setEmail(String email) {
        this.emailVerified = false;
        this.email = email;
    }

    public String getMobile() {
        return this.mobile;
    }

    public void setMobile(String mobile) {
        this.mobileVerified = false;
        this.mobile = mobile;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public boolean isMobileVerified() {
        return mobileVerified;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link OAuthUserInfo}. */
    public static class Builder {
        private String openId;
        private String unionId;
        private String nickname;
        private String avatar;
        private String email;
        private String mobile;
        private boolean emailVerified;
        private boolean mobileVerified;

        public Builder openId(String openId) {
            this.openId = openId;
            return this;
        }

        public Builder unionId(String unionId) {
            this.unionId = unionId;
            return this;
        }

        public Builder nickname(String nickname) {
            this.nickname = nickname;
            return this;
        }

        public Builder avatar(String avatar) {
            this.avatar = avatar;
            return this;
        }

        public Builder email(String email) {
            if (this.email != null && !this.email.equals(email)) {
                this.emailVerified = false;
            }
            this.email = email;
            return this;
        }

        public Builder mobile(String mobile) {
            if (this.mobile != null && !this.mobile.equals(mobile)) {
                this.mobileVerified = false;
            }
            this.mobile = mobile;
            return this;
        }

        /** Only set for an explicit provider attestation covering the returned email. */
        public Builder emailVerified(boolean verified) {
            this.emailVerified = verified;
            return this;
        }

        /** Only set for an explicit provider attestation covering the returned mobile. */
        public Builder mobileVerified(boolean verified) {
            this.mobileVerified = verified;
            return this;
        }

        public OAuthUserInfo build() {
            var profile =
                    new OAuthUserInfo(this.openId, this.unionId, this.nickname, this.avatar, this.email, this.mobile);
            profile.emailVerified = emailVerified && email != null && !email.isBlank();
            profile.mobileVerified = mobileVerified && mobile != null && !mobile.isBlank();
            return profile;
        }
    }
}
