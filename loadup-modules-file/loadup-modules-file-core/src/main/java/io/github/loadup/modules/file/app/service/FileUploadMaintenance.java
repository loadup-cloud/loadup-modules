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

import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.components.database.id.IdGenerator;
import io.github.loadup.components.dfs.DfsDirectUpload;
import io.github.loadup.components.scheduler.ScheduledTask;
import io.github.loadup.modules.file.domain.gateway.FileResourceGateway;
import io.github.loadup.modules.file.domain.model.FileReference;
import io.github.loadup.modules.file.domain.model.FileResource;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Status;
import io.github.loadup.modules.file.infrastructure.repository.FileUploadStore.Upload;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

public final class FileUploadMaintenance implements ScheduledTask {
    private static final Duration CLEANUP_GRACE = Duration.ofHours(1);
    private static final int BATCH_SIZE = 32;
    private final FileUploadStore uploads;
    private final FileResourceGateway files;
    private final DfsDirectUpload storage;
    private final Clock clock;
    private final IdGenerator ids;
    private final TransactionTemplate transactions;

    public FileUploadMaintenance(
            FileUploadStore uploads,
            FileResourceGateway files,
            DfsDirectUpload storage,
            Clock clock,
            IdGenerator ids,
            PlatformTransactionManager transactionManager) {
        this.uploads = uploads;
        this.files = files;
        this.storage = storage;
        this.clock = clock;
        this.ids = ids;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public String name() {
        return "file.upload.maintenance";
    }

    @Override
    public String defaultCron() {
        return "15 * * * * *";
    }

    @Override
    public void execute() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new CommonException(CommonResultCodeEnum.INVALID_STATE);
        }
        var cutoff = clock.instant().minus(CLEANUP_GRACE);
        for (String id : uploads.queued(now(), BATCH_SIZE)) {
            process(id, true, cutoff);
        }
        for (String id : uploads.expired(cutoff, now(), BATCH_SIZE)) {
            process(id, false, cutoff);
        }
    }

    private void process(String id, boolean publishing, Instant cutoff) {
        try {
            transactions.executeWithoutResult(ignored -> uploads.lock(id).ifPresent(upload -> {
                if (publishing && upload.status() == Status.QUEUED) {
                    publish(upload);
                } else if (!publishing
                        && upload.status() != Status.QUEUED
                        && !upload.tempCleaned()
                        && !upload.expiresAt().isAfter(cutoff)) {
                    storage.discard(id, upload.multipartId());
                    uploads.cleaned(upload, now());
                }
            }));
        } catch (RuntimeException failure) {
            LogUtil.warn(
                    FileUploadMaintenance.class,
                    "File upload maintenance failed id={} errorType={}",
                    id,
                    failure.getClass().getSimpleName());
            var now = now();
            uploads.retryLater(id, publishing, now.plusMinutes(5), now);
        }
    }

    private void publish(Upload upload) {
        boolean standalone = upload.referenceType() == null;
        String storageId = storage.archive(
                upload.id(),
                standalone ? "file-resource" : upload.referenceType(),
                standalone ? "standalone" : upload.referenceId(),
                upload.size());
        var now = now();
        files.insert(new FileResource(
                upload.id(),
                upload.owner(),
                storageId,
                upload.filename(),
                upload.contentType(),
                upload.size(),
                "s3",
                "ACTIVE",
                now,
                now));
        if (!standalone) {
            files.addReference(
                    new FileReference(ids.generate(), upload.id(), upload.referenceType(), upload.referenceId(), now));
        }
        uploads.archived(upload.id(), now);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
