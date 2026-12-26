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
package io.github.loadup.modules.file.app.port;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Upload state transitions shared by direct upload and archive maintenance. */
public interface FileUploadPort {
    void requireBusinessTransaction();

    void insert(Upload upload, LocalDateTime now);

    Optional<Upload> lock(String id);

    Optional<Upload> lockClaim(String id, String token);

    boolean claimCompletion(String id, String token, LocalDateTime now, LocalDateTime until);

    void releaseCompletion(String id, String token);

    void ready(String id, LocalDateTime now);

    void queue(String id, String type, String referenceId, LocalDateTime now);

    List<String> attachments(String owner, String type, String referenceId);

    List<String> queued(LocalDateTime now, int limit);

    List<String> expired(Instant cutoff, LocalDateTime now, int limit);

    Optional<Upload> claimMaintenance(
            String id, boolean publishing, Instant cutoff, String token, LocalDateTime now, LocalDateTime until);

    void finishArchive(String id, Status status, LocalDateTime now);

    void cleaned(Upload upload, LocalDateTime now);

    void retryLater(String id, String token, LocalDateTime retryAt, LocalDateTime now);

    /** Lifecycle state of an upload session. */
    enum Status {
        OPEN,
        READY,
        QUEUED,
        ARCHIVED,
        ARCHIVE_FAILED
    }

    /**
     * Upload session row.
     *
     * @param id session id
     * @param owner owner user identifier
     * @param filename original filename
     * @param contentType MIME content type
     * @param size declared file length in bytes
     * @param multipartId storage multipart upload identifier
     * @param expiresAt session expiry time
     * @param status lifecycle state
     * @param referenceType business reference type
     * @param referenceId business reference identifier
     * @param tempCleaned whether the temporary upload was cleaned up
     */
    record Upload(
            String id,
            String owner,
            String filename,
            String contentType,
            long size,
            String multipartId,
            Instant expiresAt,
            Status status,
            String referenceType,
            String referenceId,
            boolean tempCleaned) {}
}
