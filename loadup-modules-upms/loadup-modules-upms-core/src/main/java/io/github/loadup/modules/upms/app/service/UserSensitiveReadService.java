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
package io.github.loadup.modules.upms.app.service;

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.converter.UserSensitiveConverter;
import io.github.loadup.modules.upms.client.dto.UserSensitiveDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.UserSensitiveReadFacade;
import io.github.loadup.modules.upms.client.query.UserSensitiveQuery;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Audited facade for reading sensitive user profile fields. */
@Service
public class UserSensitiveReadService implements UserSensitiveReadFacade {
    public static final String PERMISSION = "upms:user:sensitive:read";
    private final SensitiveSubjectReader subjects;
    private final ObjectProvider<SensitiveReadAudit> audits;
    private final UserSensitiveConverter converter;

    public UserSensitiveReadService(
            SensitiveSubjectReader subjects,
            ObjectProvider<SensitiveReadAudit> audits,
            UserSensitiveConverter converter) {
        this.subjects = subjects;
        this.audits = audits;
        this.converter = converter;
    }

    public UserSensitiveDTO read(String actorId, UserSensitiveQuery query) {
        if (actorId == null
                || actorId.isBlank()
                || query == null
                || query.id() == null
                || !query.id().matches("[A-Za-z0-9_-]{1,64}")
                || query.purpose() == null) {
            throw new CommonException(UpmsResultCodeEnum.INVALID_SENSITIVE_READ_REQUEST);
        }
        var subject = subjects.authorizedSubject(actorId, query.id());
        var audit = audits.getIfAvailable();
        if (audit == null) {
            throw new CommonException(CommonResultCodeEnum.SYS_ERROR);
        }
        audit.record(actorId, subject.getId(), query.purpose());
        return converter.toDTO(subject);
    }
}
