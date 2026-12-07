/*
 * Copyright (C) 2026 LoadUp Cloud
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
package io.github.loadup.modules.file.client.dto;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

/** Value types for the direct upload workflow. */
public final class DirectFileUpload {
    private DirectFileUpload() {}

    /**
     * Request to start a direct upload.
     *
     * @param filename original filename
     * @param contentType MIME content type
     * @param size declared file length in bytes
     */
    public record Start(String filename, String contentType, long size) {}

    /**
     * Upload session returned when a direct upload starts.
     *
     * @param token upload token scoping the session
     * @param partSize size of each upload part in bytes
     * @param partCount number of parts expected
     * @param expiresAt session expiry time
     */
    public record Session(String token, long partSize, int partCount, Instant expiresAt) {
        @Override
        public String toString() {
            return "Session[partCount=" + partCount + ", expiresAt=" + expiresAt + "]";
        }
    }

    /**
     * Current state of an upload session.
     *
     * @param state session state
     * @param expiresAt session expiry time
     * @param size current uploaded size in bytes
     */
    public record Status(String state, Instant expiresAt, long size) {}

    /**
     * Access grant for one upload part or a download.
     *
     * @param url target URL
     * @param headers headers that must accompany the request
     * @param expiresAt grant expiry time
     */
    public record Grant(URI url, Map<String, String> headers, Instant expiresAt) {
        @Override
        public String toString() {
            return "Grant[expiresAt=" + expiresAt + "]";
        }
    }
}
