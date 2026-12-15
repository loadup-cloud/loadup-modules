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
package io.github.loadup.modules.transfer.test;

import io.github.loadup.modules.transfer.client.enums.TransferKind;
import io.github.loadup.modules.transfer.client.spi.ChunkedImportHandler;
import io.github.loadup.modules.transfer.client.spi.TransferContext;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

final class TransferChunkProcessHandler implements ChunkedImportHandler {
    private final JdbcTemplate jdbc;

    TransferChunkProcessHandler(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String key() {
        return TransferChunkProcessFixture.HANDLER_KEY;
    }

    @Override
    public TransferKind kind() {
        return TransferKind.IMPORT;
    }

    @Override
    public String outputFilename() {
        return "chunked-process-result.txt";
    }

    @Override
    public String outputContentType() {
        return "text/plain";
    }

    @Override
    public Chunk prepare(TransferContext context, InputStream input, String checkpoint) throws Exception {
        long offset = checkpoint == null ? 0 : Long.parseLong(checkpoint);
        skipFully(input, offset);
        byte[] payload = input.readNBytes(TransferChunkProcessFixture.CHUNK_SIZE);
        if (payload.length == 0) {
            throw new IOException("Unexpected end of source at " + offset);
        }
        long end = offset + payload.length;
        String next = end >= TransferChunkProcessFixture.TOTAL_BYTES ? null : Long.toString(end);
        int chunkNo = (int) (offset / TransferChunkProcessFixture.CHUNK_SIZE) + 1;
        String digest = TransferChunkProcessFixture.digest(payload);
        String expectedChunk = context.options().get("blockChunk");
        return new Chunk(next, () -> {
            if (Integer.toString(chunkNo).equals(expectedChunk)) {
                blockForRelease(context, "release1", "release1");
                blockForRelease(context, "release2", "release2");
            }
            jdbc.update("""
                    INSERT INTO transfer_process_marker (task_id, chunk_no, chunk_size, chunk_digest)
                    VALUES (?, ?, ?, ?)
                    """, context.taskId(), chunkNo, payload.length, digest);
        });
    }

    private static void skipFully(InputStream input, long count) throws IOException {
        long skipped = 0;
        while (skipped < count) {
            long chunk = input.skip(count - skipped);
            if (chunk <= 0) {
                if (input.read() == -1) {
                    throw new IOException("Unexpected end of source while skipping");
                }
                chunk = 1;
            }
            skipped += chunk;
        }
    }

    private static void blockForRelease(TransferContext context, String signalMarker, String releaseOption) {
        Path signal = Path.of(Objects.requireNonNull(context.options().get("signal"), "signal"));
        Path release = Path.of(Objects.requireNonNull(context.options().get(releaseOption), releaseOption));
        if (Files.exists(release)) {
            return;
        }
        try {
            Files.writeString(signal, signalMarker);
            while (!Files.exists(release)) {
                try {
                    Thread.sleep(25);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for " + releaseOption, interrupted);
                }
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
