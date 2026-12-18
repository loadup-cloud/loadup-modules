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

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;

/** Normalizes external OAuth provider codes. */
public final class OAuthProviderCode {

    /** GitHub */
    public static final String GITHUB = "github";

    public static final String WECHAT = "wechat";

    /** Google */
    public static final String GOOGLE = "google";

    private OAuthProviderCode() {
        throw new CommonException(UpmsResultCodeEnum.UTILITY_CLASS);
    }
}
