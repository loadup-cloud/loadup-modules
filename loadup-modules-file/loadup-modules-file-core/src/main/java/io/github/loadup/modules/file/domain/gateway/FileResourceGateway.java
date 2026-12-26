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
package io.github.loadup.modules.file.domain.gateway;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import java.util.List;
import java.util.Optional;

/** Persistence gateway for file resources and references. */
public interface FileResourceGateway {
    void insert(FileResource file);

    Optional<FileResource> find(String id);

    Optional<FileResource> lock(String id);

    PageResult<FileResource> list(String ownerId, int page, int size);

    void finishUpload(FileResource file);

    void publishStaged(String id, String owner);

    List<String> staleOutputs(int limit);

    boolean discardStaged(String id);

    void markPending(String id);

    void markDeleted(String id);

    void deferDeletion(String id);

    List<FileResource> pending(int limit);

    void addReference(FileReference reference);

    void removeReference(String fileId, String referenceType, String referenceId);

    long countReferences(String fileId);

    List<FileReference> references(String fileId);
}
