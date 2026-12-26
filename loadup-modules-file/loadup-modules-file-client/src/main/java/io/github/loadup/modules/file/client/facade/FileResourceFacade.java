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
package io.github.loadup.modules.file.client.facade;

import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.dto.FileReferenceDTO;
import io.github.loadup.modules.file.client.dto.FileResourceDTO;
import java.io.InputStream;
import java.util.List;

/** Facade for file resource retrieval and management. */
public interface FileResourceFacade {
    FileResourceDTO upload(String ownerId, String filename, String contentType, long size, InputStream content);

    /** Private until publishStaged joins the owning business transaction. */
    default String stageOutput(String ownerId, String filename, String contentType, long size, InputStream content) {
        throw new UnsupportedOperationException("Staged output storage is required");
    }

    default void publishStaged(String id, String ownerId) {
        throw new UnsupportedOperationException("Staged output storage is required");
    }

    default void purgeStaged(int limit) {}

    FileResourceDTO get(String id, String actorId, boolean admin);

    FileDownload download(String id, String actorId, boolean admin);

    PageDTO<FileResourceDTO> list(String actorId, boolean admin, String ownerId, int page, int size);

    FileReferenceDTO attach(String id, String actorId, boolean admin, String referenceType, String referenceId);

    void detach(String id, String actorId, boolean admin, String referenceType, String referenceId);

    List<FileReferenceDTO> references(String id, String actorId, boolean admin);

    void requestDeletion(String id, String actorId, boolean admin);

    /** Clean a batch of committed deletion intents outside a business transaction. */
    int cleanupPending(int limit);

    /** Clean committed deletion intents. Inside a transaction, run after a successful commit. */
    void cleanup(String id);
}
