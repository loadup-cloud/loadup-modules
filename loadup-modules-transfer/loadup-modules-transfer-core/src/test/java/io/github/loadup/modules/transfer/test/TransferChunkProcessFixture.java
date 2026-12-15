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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

final class TransferChunkProcessFixture {
    static final String HANDLER_KEY = "chunked-process";
    static final int CHUNK_SIZE = 256 * 1024;
    static final int CHUNK_COUNT = 4;
    static final int TOTAL_BYTES = CHUNK_SIZE * CHUNK_COUNT;

    private TransferChunkProcessFixture() {}

    static byte[] content() {
        byte[] bytes = new byte[TOTAL_BYTES];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) ((index * 31 + 17) & 0xff);
        }
        return bytes;
    }

    static InputStream stream() {
        return new ByteArrayInputStream(content());
    }

    static String digest(byte[] payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    static List<String> chunkDigests() {
        byte[] all = content();
        List<String> digests = new ArrayList<>();
        for (int chunk = 0; chunk < CHUNK_COUNT; chunk++) {
            byte[] part = new byte[CHUNK_SIZE];
            System.arraycopy(all, chunk * CHUNK_SIZE, part, 0, CHUNK_SIZE);
            digests.add(digest(part));
        }
        return List.copyOf(digests);
    }
}
