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
package io.github.loadup.modules.file.app.service;

import static io.github.loadup.modules.file.client.error.FileResultCodeEnum.FILE_NOT_FOUND;
import static io.github.loadup.modules.file.client.error.FileResultCodeEnum.UPLOAD_CONFLICT;
import static io.github.loadup.modules.file.client.error.FileResultCodeEnum.UPLOAD_EXPIRED;
import static io.github.loadup.modules.file.client.error.FileResultCodeEnum.UPLOAD_INCOMPLETE;
import static io.github.loadup.modules.file.client.error.FileResultCodeEnum.UPLOAD_INVALID;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.modules.file.client.dto.DirectFileUpload;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Grant;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Session;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Start;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Status;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Upload;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Direct upload facade coordinating sessions, grants, and finalization. */
public class FileUploadService implements FileUploadFacade {
    private static final long PART_SIZE = 16L * 1024 * 1024;
    private static final Duration SESSION_TTL = Duration.ofHours(24);
    private static final Duration URL_TTL = Duration.ofMinutes(10);
    private final FileUploadStore uploads;
    private final DfsDirectUpload storage;
    private final Clock clock;

    public FileUploadService(FileUploadStore uploads, DfsDirectUpload storage, Clock clock) {
        this.uploads = uploads;
        this.storage = storage;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Session start(String owner, Start command) {
        if (owner == null
                || owner.isBlank()
                || owner.length() > 64
                || command == null
                || command.size() < 0
                || command.size() > DfsDirectUpload.MAX_ARCHIVABLE_BYTES) {
            throw new CommonException(UPLOAD_INVALID);
        }
        String filename = command.filename();
        if (filename == null
                || filename.isBlank()
                || filename.length() > 255
                || filename.contains("/")
                || filename.contains("\\")
                || filename.chars().anyMatch(Character::isISOControl)) {
            throw new CommonException(UPLOAD_INVALID);
        }
        String type = command.contentType();
        if (type == null || type.isBlank()) {
            type = "application/octet-stream";
        }
        if (type.length() > 255 || !type.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")) {
            throw new CommonException(UPLOAD_INVALID);
        }
        String token = UUID.randomUUID().toString();
        var instant = clock.instant();
        var expiry = instant.plus(SESSION_TTL);
        String multipartId = command.size() > PART_SIZE ? storage.startMultipart(token, type) : null;
        uploads.insert(
                new Upload(
                        token,
                        owner,
                        filename,
                        type,
                        command.size(),
                        multipartId,
                        expiry,
                        Status.OPEN,
                        null,
                        null,
                        false),
                LocalDateTime.ofInstant(instant, clock.getZone()));
        return new Session(
                token, multipartId == null ? 0 : PART_SIZE, multipartId == null ? 1 : parts(command.size()), expiry);
    }

    @Override
    @Transactional
    public Grant sign(String owner, String token, Integer partNumber) {
        Upload upload = owned(owner, token);
        requireLive(upload);
        if (upload.status() != Status.OPEN) {
            throw new CommonException(UPLOAD_CONFLICT);
        }
        long seconds = Duration.between(clock.instant(), upload.expiresAt()).toSeconds();
        if (seconds < 1) {
            throw new CommonException(UPLOAD_EXPIRED);
        }
        Duration ttl = Duration.ofSeconds(Math.min(seconds, URL_TTL.toSeconds()));
        DfsDirectUpload.UploadGrant grant;
        if (upload.multipartId() == null && partNumber == null) {
            grant = storage.signUpload(token, upload.contentType(), upload.size(), ttl);
        } else if (upload.multipartId() != null
                && partNumber != null
                && partNumber >= 1
                && partNumber <= parts(upload.size())) {
            long length = Math.min(PART_SIZE, upload.size() - (partNumber - 1) * PART_SIZE);
            grant = storage.signPart(token, upload.multipartId(), partNumber, length, ttl);
        } else {
            throw new CommonException(UPLOAD_INVALID);
        }
        return new Grant(grant.url(), grant.headers(), grant.expiresAt());
    }

    @Override
    @Transactional
    public void complete(String owner, String token) {
        Upload upload = owned(owner, token);
        if (upload.status() == Status.ARCHIVE_FAILED) {
            throw new CommonException(UPLOAD_CONFLICT);
        }
        if (upload.status() != Status.OPEN) {
            return;
        }
        requireLive(upload);
        if (!storage.complete(token, upload.multipartId(), upload.size(), PART_SIZE)) {
            throw new CommonException(UPLOAD_INCOMPLETE);
        }
        uploads.ready(token, now());
    }

    @Override
    @Transactional
    public DirectFileUpload.Status status(String owner, String token) {
        Upload upload = owned(owner, token);
        boolean awaitingSubmission = upload.status() == Status.OPEN || upload.status() == Status.READY;
        String state = awaitingSubmission && !clock.instant().isBefore(upload.expiresAt())
                ? "EXPIRED"
                : upload.status().name();
        return new DirectFileUpload.Status(state, upload.expiresAt(), upload.size());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void archive(String owner, String token, String referenceType, String referenceId) {
        requireSegment(referenceType, 64);
        requireSegment(referenceId, 128);
        queueArchive(owner, token, referenceType, referenceId);
    }

    @Override
    @Transactional
    public void archiveResource(String owner, String token) {
        queueArchive(owner, token, null, null);
    }

    private void queueArchive(String owner, String token, String referenceType, String referenceId) {
        uploads.requireBusinessTransaction();
        Upload upload = owned(owner, token);
        if (upload.status() == Status.QUEUED || upload.status() == Status.ARCHIVED) {
            if (Objects.equals(referenceType, upload.referenceType())
                    && Objects.equals(referenceId, upload.referenceId())) {
                return;
            }
            throw new CommonException(UPLOAD_CONFLICT);
        }
        if (upload.status() == Status.ARCHIVE_FAILED) {
            throw new CommonException(UPLOAD_CONFLICT);
        }
        requireLive(upload);
        if (upload.status() != Status.READY) {
            throw new CommonException(UPLOAD_INCOMPLETE);
        }
        uploads.queue(token, referenceType, referenceId, now());
    }

    @Override
    public List<String> attachments(String owner, String referenceType, String referenceId) {
        return uploads.attachments(owner, referenceType, referenceId);
    }

    private Upload owned(String owner, String token) {
        requireSegment(token, 64);
        return uploads.lock(token)
                .filter(upload -> upload.owner().equals(owner))
                .orElseThrow(() -> new CommonException(FILE_NOT_FOUND));
    }

    private void requireLive(Upload upload) {
        if (!clock.instant().isBefore(upload.expiresAt())) {
            throw new CommonException(UPLOAD_EXPIRED);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static int parts(long size) {
        return Math.toIntExact((size - 1) / PART_SIZE + 1);
    }

    private static void requireSegment(String value, int max) {
        if (value == null || value.length() > max || !value.matches("[A-Za-z0-9_-]+")) {
            throw new CommonException(UPLOAD_INVALID);
        }
    }
}
