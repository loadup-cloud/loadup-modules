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
package io.github.loadup.modules.upms.app.strategy;

import io.github.loadup.commons.json.ToStringAsJson;
import io.github.loadup.commons.masking.MaskType;
import io.github.loadup.commons.masking.Masked;
import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

/** Login credentials supplied to a {@link LoginStrategy}. */
public class LoginCredentials implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String loginType;

    private String username;

    private String password;

    private String mobile;

    @Masked(MaskType.FULL)
    private String smsCode;

    private String email;

    @Masked(MaskType.FULL)
    private String emailCode;

    private String provider;

    @Masked(MaskType.FULL)
    private String code;

    private String state;

    private String redirectUri;

    private String ipAddress;

    private String userAgent;

    private String captchaKey;

    @Masked(MaskType.FULL)
    private String captchaCode;

    private Map<String, Object> extra = new HashMap<>();

    public LoginCredentials(
            String loginType,
            String username,
            String password,
            String mobile,
            String smsCode,
            String email,
            String emailCode,
            String provider,
            String code,
            String state,
            String redirectUri,
            String ipAddress,
            String userAgent,
            String captchaKey,
            String captchaCode,
            Map<String, Object> extra) {
        this.loginType = loginType;
        this.username = username;
        this.password = password;
        this.mobile = mobile;
        this.smsCode = smsCode;
        this.email = email;
        this.emailCode = emailCode;
        this.provider = provider;
        this.code = code;
        this.state = state;
        this.redirectUri = redirectUri;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.captchaKey = captchaKey;
        this.captchaCode = captchaCode;
        this.extra = extra;
    }

    public LoginCredentials() {}

    public static Builder builder() {
        return new Builder();
    }

    public String getLoginType() {
        return this.loginType;
    }

    public void setLoginType(String loginType) {
        this.loginType = loginType;
    }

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

    public String getMobile() {
        return this.mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public String getSmsCode() {
        return this.smsCode;
    }

    public void setSmsCode(String smsCode) {
        this.smsCode = smsCode;
    }

    public String getEmail() {
        return this.email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getEmailCode() {
        return this.emailCode;
    }

    public void setEmailCode(String emailCode) {
        this.emailCode = emailCode;
    }

    public String getProvider() {
        return this.provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getCode() {
        return this.code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getState() {
        return this.state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getRedirectUri() {
        return this.redirectUri;
    }

    public void setRedirectUri(String redirectUri) {
        this.redirectUri = redirectUri;
    }

    public String getIpAddress() {
        return this.ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getUserAgent() {
        return this.userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getCaptchaKey() {
        return this.captchaKey;
    }

    public void setCaptchaKey(String captchaKey) {
        this.captchaKey = captchaKey;
    }

    public String getCaptchaCode() {
        return this.captchaCode;
    }

    public void setCaptchaCode(String captchaCode) {
        this.captchaCode = captchaCode;
    }

    public Map<String, Object> getExtra() {
        return this.extra;
    }

    public void setExtra(Map<String, Object> extra) {
        this.extra = extra;
    }

    @Override
    public String toString() {
        return ToStringAsJson.reflectionToString(this);
    }

    /** Fluent builder for {@link LoginCredentials}. */
    public static class Builder {
        private String loginType;
        private String username;
        private String password;
        private String mobile;

        @Masked(MaskType.FULL)
        private String smsCode;

        private String email;

        @Masked(MaskType.FULL)
        private String emailCode;

        private String provider;

        @Masked(MaskType.FULL)
        private String code;

        private String state;
        private String redirectUri;
        private String ipAddress;
        private String userAgent;
        private String captchaKey;

        @Masked(MaskType.FULL)
        private String captchaCode;

        private Map<String, Object> extra = new HashMap<>();

        public Builder loginType(String loginType) {
            this.loginType = loginType;
            return this;
        }

        public Builder username(String username) {
            this.username = username;
            return this;
        }

        public Builder password(String password) {
            this.password = password;
            return this;
        }

        public Builder mobile(String mobile) {
            this.mobile = mobile;
            return this;
        }

        public Builder smsCode(String smsCode) {
            this.smsCode = smsCode;
            return this;
        }

        public Builder email(String email) {
            this.email = email;
            return this;
        }

        public Builder emailCode(String emailCode) {
            this.emailCode = emailCode;
            return this;
        }

        public Builder provider(String provider) {
            this.provider = provider;
            return this;
        }

        public Builder code(String code) {
            this.code = code;
            return this;
        }

        public Builder state(String state) {
            this.state = state;
            return this;
        }

        public Builder redirectUri(String redirectUri) {
            this.redirectUri = redirectUri;
            return this;
        }

        public Builder ipAddress(String ipAddress) {
            this.ipAddress = ipAddress;
            return this;
        }

        public Builder userAgent(String userAgent) {
            this.userAgent = userAgent;
            return this;
        }

        public Builder captchaKey(String captchaKey) {
            this.captchaKey = captchaKey;
            return this;
        }

        public Builder captchaCode(String captchaCode) {
            this.captchaCode = captchaCode;
            return this;
        }

        public Builder extra(Map<String, Object> extra) {
            this.extra = extra;
            return this;
        }

        public LoginCredentials build() {
            return new LoginCredentials(
                    this.loginType,
                    this.username,
                    this.password,
                    this.mobile,
                    this.smsCode,
                    this.email,
                    this.emailCode,
                    this.provider,
                    this.code,
                    this.state,
                    this.redirectUri,
                    this.ipAddress,
                    this.userAgent,
                    this.captchaKey,
                    this.captchaCode,
                    this.extra);
        }
    }
}
