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
package io.github.loadup.modules.upms.domain.service;

import java.util.List;
import java.util.function.Consumer;

/** Bounds IN parameters when assembling paged results and trees. */
public final class ReadBatches {
    private static final int SIZE = 256;

    private ReadBatches() {}

    public static void batches(List<String> ids, Consumer<List<String>> action) {
        for (int start = 0; start < ids.size(); start += SIZE) {
            action.accept(ids.subList(start, Math.min(start + SIZE, ids.size())));
        }
    }
}
