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
package io.github.loadup.modules.gotone.infrastructure.repository;

import io.github.loadup.components.database.dataobject.BaseDO;
import io.github.loadup.components.database.id.IdGenerator;
import java.time.Clock;
import java.time.LocalDateTime;

/** Assigns generated IDs and supplies shared-clock time for Gotone persistence. */
public record GotoneRows(IdGenerator ids, Clock clock) {
    /** Assigns an ID to a new row; Spring Data JDBC auditing fills audit timestamps on insert. */
    public <T extends BaseDO> T create(T row) {
        row.setId(ids.generate());
        return row;
    }

    /** Returns the shared-clock local time for explicit SQL timestamps. */
    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
