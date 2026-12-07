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
package io.github.loadup.modules.transfer.client.command;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/**
 * Command to submit a transfer task.
 *
 * @param handlerKey handler key
 * @param sourceFileId uploaded source file identifier
 * @param sourceUploadToken completed direct upload token for an import source
 * @param options handler-specific options
 */
public record TransferTaskSubmitCommand(
        @Schema(description = "Handler key") String handlerKey,

        @Schema(description = "Uploaded source file identifier")
        String sourceFileId,

        @Schema(description = "Completed direct upload token for an import source")
        String sourceUploadToken,

        @Schema(description = "Handler-specific options; do not place credentials here")
        Map<String, String> options) {
    @Override
    public String toString() {
        return "TransferTaskSubmitCommand[handlerKey=" + handlerKey + "]";
    }
}
