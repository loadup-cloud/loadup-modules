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
package io.github.loadup.modules.audit.app.service;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.modules.audit.app.converter.AuditDTOConverter;
import io.github.loadup.modules.audit.client.command.AuditRecordCommand;
import io.github.loadup.modules.audit.client.dto.AuditEventDTO;
import io.github.loadup.modules.audit.client.error.AuditResultCodeEnum;
import io.github.loadup.modules.audit.client.facade.AuditFacade;
import io.github.loadup.modules.audit.client.query.AuditPageQuery;
import io.github.loadup.modules.audit.domain.gateway.AuditGateway;
import io.github.loadup.modules.audit.domain.model.AuditEvent;
import java.time.Clock;
import java.time.LocalDateTime;

/** Audit facade backed by the audit gateway. */
public class AuditService implements AuditFacade {
    private final Clock clock;
    private final IdGenerator ids;
    private final AuditDTOConverter converter;
    private final AuditGateway repository;

    public AuditService(AuditGateway repository, AuditDTOConverter converter, Clock clock, IdGenerator ids) {
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
        this.repository = repository;
    }

    public void record(AuditRecordCommand write) {
        if (write == null || write.action() == null || write.action().isBlank()) {
            throw new CommonException(AuditResultCodeEnum.AUDIT_ACTION_IS_REQUIRED);
        }
        repository.insert(new AuditEvent(
                ids.generate(),
                write.actorId(),
                write.action(),
                write.method(),
                write.path(),
                write.outcome(),
                write.traceId(),
                LocalDateTime.ofInstant(clock.instant(), clock.getZone())));
    }

    public PageDTO<AuditEventDTO> search(AuditPageQuery query) {
        return converter.toPageDTO(repository.search(converter.toDomain(query)));
    }
}
