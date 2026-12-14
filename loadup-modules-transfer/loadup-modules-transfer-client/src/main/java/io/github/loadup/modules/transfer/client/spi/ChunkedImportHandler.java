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
package io.github.loadup.modules.transfer.client.spi;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/** Reads a bounded batch outside the transaction and defers local JDBC writes to commit. */
public interface ChunkedImportHandler extends TransferHandler {
    record Chunk(String nextCheckpoint, Runnable write) {
        public Chunk {
            Objects.requireNonNull(write);
            if (nextCheckpoint != null && (nextCheckpoint.isBlank() || nextCheckpoint.length() > 1024)) {
                throw new IllegalArgumentException("Invalid import cursor");
            }
        }
    }

    Chunk prepare(TransferContext context, InputStream input, String checkpoint) throws Exception;

    @Override
    default void process(TransferContext context, InputStream input, OutputStream output) {
        throw new UnsupportedOperationException("Chunked imports require a fenced commit");
    }
}
