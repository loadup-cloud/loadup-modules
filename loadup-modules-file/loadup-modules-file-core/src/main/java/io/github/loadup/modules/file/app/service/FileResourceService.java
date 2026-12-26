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
package io.github.loadup.modules.file.app.service;

import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.dfs.DfsTemplate;
import io.github.loadup.components.dfs.model.FileMetadata;
import io.github.loadup.components.dfs.model.FileUploadRequest;
import io.github.loadup.modules.file.app.converter.FileDTOConverter;
import io.github.loadup.modules.file.client.dto.FileDownload;
import io.github.loadup.modules.file.client.dto.FileReferenceDTO;
import io.github.loadup.modules.file.client.dto.FileResourceDTO;
import io.github.loadup.modules.file.client.error.FileResultCodeEnum;
import io.github.loadup.modules.file.client.facade.FileResourceFacade;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** File facade backed by the file resource gateway and DFS storage. */
public class FileResourceService implements FileResourceFacade {
    private final Clock clock;
    private final IdGenerator ids;
    private final FileDTOConverter converter;
    private final FileResourceGateway repository;
    private final DfsTemplate dfs;
    private final TransactionTemplate outsideTransaction;

    public FileResourceService(
            FileResourceGateway repository,
            DfsTemplate dfs,
            FileDTOConverter converter,
            Clock clock,
            IdGenerator ids,
            PlatformTransactionManager transactionManager) {
        this.clock = clock;
        this.ids = ids;
        this.converter = converter;
        this.repository = repository;
        this.dfs = dfs;
        this.outsideTransaction = new TransactionTemplate(transactionManager);
        this.outsideTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
    }

    private static void authorize(FileResource file, String actorId, boolean admin) {
        if (!admin && !file.ownerId().equals(actorId)) {
            throw new CommonException(FileResultCodeEnum.FILE_NOT_FOUND);
        }
    }

    private static String key(String value) {
        String result = required(value, 128);
        if (!result.matches("[A-Za-z0-9_.:-]+")) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        return result;
    }

    private static String required(String value, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        return value.trim();
    }

    public FileResourceDTO upload(String ownerId, String filename, String contentType, long size, InputStream content) {
        return converter.toDTO(store(ownerId, filename, contentType, size, content, "ACTIVE"));
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public String stageOutput(String ownerId, String filename, String contentType, long size, InputStream content) {
        return store(ownerId, filename, contentType, size, content, "STAGED").id();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishStaged(String id, String ownerId) {
        repository.publishStaged(required(id, 64), required(ownerId, 64));
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void purgeStaged(int limit) {
        if (limit < 1 || limit > 1000) {
            throw new CommonException(FileResultCodeEnum.LIMIT_MUST_BE_BETWEEN_1_AND_1000);
        }
        for (String id : repository.staleOutputs(limit)) {
            if (repository.discardStaged(id)) {
                cleanup(id);
            }
        }
    }

    private FileResource store(
            String ownerId, String filename, String contentType, long size, InputStream content, String state) {
        String owner = required(ownerId, 64);
        String safeName = required(filename, 255);
        if (safeName.contains("/")
                || safeName.contains("\\")
                || safeName.chars().anyMatch(Character::isISOControl)) {
            throw new CommonException(FileResultCodeEnum.FILENAME_CONTAINS_INVALID_CHARACTERS);
        }
        if (content == null || size < 0) {
            throw new CommonException(FileResultCodeEnum.INVALID_FILE_CONTENT);
        }
        String type =
                contentType == null || contentType.isBlank() ? "application/octet-stream" : required(contentType, 255);
        String id = ids.generate();
        boolean transactional = hasTransactionSynchronization();
        FileMetadata stored = dfs.upload(
                new FileUploadRequest(safeName, content, size, type, "resources/" + UUID.randomUUID(), Map.of()));
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        FileResource file = new FileResource(
                id, owner, stored.fileId(), safeName, type, stored.size(), stored.provider(), state, now, now);
        try {
            repository.insert(file);
        } catch (RuntimeException failure) {
            if (transactional) {
                registerUploadCleanup(id, stored.fileId(), true);
            } else {
                try {
                    dfs.delete(stored.fileId());
                } catch (RuntimeException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
        if (transactional) {
            registerUploadCleanup(id, stored.fileId(), false);
        }
        return file;
    }

    private static boolean hasTransactionSynchronization() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new CommonException(CommonResultCodeEnum.SYS_ERROR);
        }
        return true;
    }

    private void registerUploadCleanup(String id, String storageId, boolean insertFailed) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private final Set<Object> laterSavepoints = Collections.newSetFromMap(new IdentityHashMap<>());
            private boolean rolledBackToSavepoint;

            @Override
            public void savepoint(Object savepoint) {
                laterSavepoints.add(savepoint);
            }

            @Override
            public void savepointRollback(Object savepoint) {
                // Savepoints created before this upload roll back its metadata too.
                if (!laterSavepoints.contains(savepoint)) {
                    rolledBackToSavepoint = true;
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK
                        || (status == STATUS_COMMITTED && (insertFailed || rolledBackToSavepoint))) {
                    compensate();
                }
            }

            private void compensate() {
                try {
                    outsideTransaction.executeWithoutResult(status -> dfs.delete(storageId));
                } catch (RuntimeException failure) {
                    LogUtil.warn(
                            FileResourceService.class,
                            "Unable to compensate file upload resourceId={} storageId={} errorType={}",
                            id,
                            storageId,
                            failure.getClass().getSimpleName());
                }
            }
        });
    }

    private static void logCleanupFailure(String id, RuntimeException failure) {
        LogUtil.warn(
                FileResourceService.class,
                "Unable to clean up file resource {} errorType={}",
                id,
                failure.getClass().getSimpleName());
    }

    public FileResourceDTO get(String id, String actorId, boolean admin) {
        return converter.toDTO(requireFile(id, actorId, admin));
    }

    private FileResource requireFile(String id, String actorId, boolean admin) {
        FileResource file = repository
                .find(required(id, 64))
                .filter(item -> "ACTIVE".equals(item.state()))
                .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_NOT_FOUND));
        authorize(file, actorId, admin);
        return file;
    }

    public FileDownload download(String id, String actorId, boolean admin) {
        FileResource file = requireFile(id, actorId, admin);
        var stored = dfs.download(file.storageId());
        return new FileDownload(stored.metadata().fileId(), stored.content(), stored.contentLength());
    }

    public PageDTO<FileResourceDTO> list(String actorId, boolean admin, String ownerId, int page, int size) {
        PageQuery.normalized(page, size, FileResultCodeEnum.INVALID_PAGE);
        String owner = admin && ownerId != null && !ownerId.isBlank() ? required(ownerId, 64) : required(actorId, 64);
        return converter.toPageDTO(repository.list(owner, page, size));
    }

    @Transactional
    public FileReferenceDTO attach(String id, String actorId, boolean admin, String referenceType, String referenceId) {
        FileResource file = lockActive(id, actorId, admin);
        FileReference reference = new FileReference(
                ids.generate(),
                file.id(),
                key(referenceType),
                key(referenceId),
                LocalDateTime.ofInstant(clock.instant(), clock.getZone()));
        repository.addReference(reference);
        return converter.toDTO(reference);
    }

    @Transactional
    public void detach(String id, String actorId, boolean admin, String referenceType, String referenceId) {
        lockActive(id, actorId, admin);
        repository.removeReference(id, key(referenceType), key(referenceId));
    }

    public List<FileReferenceDTO> references(String id, String actorId, boolean admin) {
        FileResource file = requireFile(id, actorId, admin);
        return converter.toReferenceDTOs(repository.references(file.id()));
    }

    /** Commit the pending state before calling DFS; retry cleanupPending after storage failure. */
    @Transactional
    public void requestDeletion(String id, String actorId, boolean admin) {
        FileResource file = lockActive(id, actorId, admin);
        if (repository.countReferences(file.id()) > 0) {
            throw new CommonException(FileResultCodeEnum.FILE_IS_REFERENCED_BY_A_BUSINESS_OBJECT);
        }
        repository.markPending(file.id());
    }

    /** Idempotent cleanup entry point for operators or a scheduler. */
    public int cleanupPending(int limit) {
        if (limit < 1 || limit > 1000) {
            throw new CommonException(FileResultCodeEnum.LIMIT_MUST_BE_BETWEEN_1_AND_1000);
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new CommonException(CommonResultCodeEnum.INVALID_STATE);
        }
        int cleaned = 0;
        RuntimeException failure = null;
        for (FileResource file : repository.pending(limit)) {
            try {
                deletePending(file);
                cleaned++;
            } catch (RuntimeException ex) {
                if (failure == null) {
                    failure = new CommonException(FileResultCodeEnum.SOME_PENDING_FILE_DELETIONS_FAILED);
                }
                failure.addSuppressed(ex);
            }
        }
        if (failure != null) {
            throw failure;
        }
        return cleaned;
    }

    public void cleanup(String id) {
        String fileId = required(id, 64);
        if (hasTransactionSynchronization()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        outsideTransaction.executeWithoutResult(status -> repository
                                .find(fileId)
                                .filter(file -> "PENDING_DELETE".equals(file.state()))
                                .ifPresent(FileResourceService.this::deletePending));
                    } catch (RuntimeException failure) {
                        logCleanupFailure(fileId, failure);
                    }
                }
            });
            return;
        }
        outsideTransaction.executeWithoutResult(status -> {
            FileResource file = repository
                    .find(fileId)
                    .filter(item -> "PENDING_DELETE".equals(item.state()) || "DELETED".equals(item.state()))
                    .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_IS_NOT_PENDING_DELETION));
            if ("PENDING_DELETE".equals(file.state())) {
                deletePending(file);
            }
        });
    }

    private void deletePending(FileResource file) {
        dfs.delete(file.storageId());
        repository.markDeleted(file.id());
    }

    private FileResource lockActive(String id, String actorId, boolean admin) {
        FileResource file = repository
                .lock(required(id, 64))
                .filter(item -> "ACTIVE".equals(item.state()))
                .orElseThrow(() -> new CommonException(FileResultCodeEnum.FILE_NOT_FOUND));
        authorize(file, actorId, admin);
        return file;
    }
}
