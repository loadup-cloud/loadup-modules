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

import io.github.loadup.modules.transfer.client.enums.TransferKind;
import java.io.InputStream;
import java.io.OutputStream;

/** SPI for implementing an import or export handler. */
public interface TransferHandler {
    String key();

    TransferKind kind();

    String outputFilename();

    String outputContentType();

    void process(TransferContext context, InputStream input, OutputStream output) throws Exception;
}
