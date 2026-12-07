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
package io.github.loadup.modules.file.client.facade;

import io.github.loadup.modules.file.client.dto.DirectFileUpload.Grant;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Session;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Start;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Status;
import java.util.List;

/** Facade for the direct upload workflow. */
public interface FileUploadFacade {
    Session start(String owner, Start command);

    Grant sign(String owner, String token, Integer partNumber);

    void complete(String owner, String token);

    Status status(String owner, String token);

    /** Register archive intent in the caller's business transaction. The token is the eventual file ID. */
    void archive(String owner, String token, String referenceType, String referenceId);

    /** Queue a standalone resource owned by the caller. The token is the eventual file ID. */
    void archiveResource(String owner, String token);

    List<String> attachments(String owner, String referenceType, String referenceId);
}
