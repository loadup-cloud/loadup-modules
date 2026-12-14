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
package io.github.loadup.modules.transfer.client.facade;

import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.modules.transfer.client.dto.TransferTaskDTO;
import io.github.loadup.modules.transfer.client.enums.TransferKind;
import io.github.loadup.modules.transfer.client.query.TransferTaskPageQuery;
import java.util.Map;

/** Facade for submitting and tracking transfer tasks. */
public interface TransferTaskFacade {
    TransferTaskDTO submit(
            String ownerId, TransferKind kind, String handlerKey, String sourceFileId, Map<String, String> options);

    TransferTaskDTO submit(
            String ownerId,
            TransferKind kind,
            String handlerKey,
            String sourceFileId,
            String sourceUploadToken,
            Map<String, String> options);

    ImportSettings importSettings();

    TransferTaskDTO resolve(
            String id, long generation, String actor, boolean admin, String evidence, boolean completed);

    /**
     * Import capability settings.
     *
     * @param directUpload whether direct upload is available
     * @param maxInputBytes maximum accepted input size in bytes
     */
    record ImportSettings(boolean directUpload, long maxInputBytes) {}

    TransferTaskDTO get(String id, String actorId, boolean admin);

    default PageDTO<TransferTaskDTO> list(String actorId, boolean admin, String ownerId, int page, int size) {
        return list(actorId, admin, new TransferTaskPageQuery(ownerId, page, size));
    }

    PageDTO<TransferTaskDTO> list(String actorId, boolean admin, TransferTaskPageQuery query);

    TransferTaskDTO retry(String id, String actorId, boolean admin);

    TransferTaskDTO retry(String id, String actorId, boolean admin, String sourceFileId, String sourceUploadToken);
}
