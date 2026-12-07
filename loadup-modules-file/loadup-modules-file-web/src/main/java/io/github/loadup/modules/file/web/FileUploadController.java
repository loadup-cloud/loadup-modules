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
package io.github.loadup.modules.file.web;

import io.github.loadup.commons.result.SuccessResponse;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Grant;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Session;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Start;
import io.github.loadup.modules.file.client.dto.DirectFileUpload.Status;
import io.github.loadup.modules.file.client.facade.FileUploadFacade;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for the direct upload workflow. */
@RestController
@ConditionalOnBean(FileUploadFacade.class)
@RequestMapping("/files/uploads")
@PreAuthorize("isAuthenticated()")
public class FileUploadController {
    private final FileUploadFacade uploads;

    public FileUploadController(FileUploadFacade uploads) {
        this.uploads = uploads;
    }

    @PostMapping
    public ResponseEntity<SuccessResponse<Session>> start(@RequestBody Start command, Authentication authentication) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(SuccessResponse.of(uploads.start(FileResourceController.actor(authentication), command)));
    }

    @PostMapping("/{token}/grant")
    public ResponseEntity<SuccessResponse<Grant>> grant(
            @PathVariable String token,
            @RequestParam(required = false) Integer partNumber,
            Authentication authentication) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(SuccessResponse.of(
                        uploads.sign(FileResourceController.actor(authentication), token, partNumber)));
    }

    @PostMapping("/{token}/complete")
    public SuccessResponse<Void> complete(@PathVariable String token, Authentication authentication) {
        uploads.complete(FileResourceController.actor(authentication), token);
        return SuccessResponse.success();
    }

    @PostMapping("/{token}/archive")
    public SuccessResponse<Void> archiveResource(@PathVariable String token, Authentication authentication) {
        uploads.archiveResource(FileResourceController.actor(authentication), token);
        return SuccessResponse.success();
    }

    @GetMapping("/{token}")
    public SuccessResponse<Status> status(@PathVariable String token, Authentication authentication) {
        return SuccessResponse.of(uploads.status(FileResourceController.actor(authentication), token));
    }
}
