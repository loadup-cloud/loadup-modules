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
package io.github.loadup.modules.transfer.web;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.request.query.IdQuery;
import io.github.loadup.commons.result.PageResponse;
import io.github.loadup.commons.result.SuccessResponse;
import io.github.loadup.components.authorization.model.LoadUpUser;
import io.github.loadup.modules.transfer.client.command.TransferTaskRetryCommand;
import io.github.loadup.modules.transfer.client.command.TransferTaskSubmitCommand;
import io.github.loadup.modules.transfer.client.dto.ResultFileDTO;
import io.github.loadup.modules.transfer.client.dto.TransferTaskDTO;
import io.github.loadup.modules.transfer.client.dto.TransferViewDTO;
import io.github.loadup.modules.transfer.client.enums.TransferKind;
import io.github.loadup.modules.transfer.client.enums.TransferStatus;
import io.github.loadup.modules.transfer.client.error.TransferResultCodeEnum;
import io.github.loadup.modules.transfer.client.facade.TransferTaskFacade;
import io.github.loadup.modules.transfer.client.query.TransferTaskPageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for import and export tasks. */
@RestController
@RequestMapping("/transfer-tasks")
@Tag(name = "Import Export Tasks", description = "Asynchronous import and export tasks")
public class TransferTaskController {
    private final TransferWebConverter converter;
    private final TransferTaskFacade service;

    public TransferTaskController(TransferTaskFacade service, TransferWebConverter converter) {
        this.converter = converter;
        this.service = service;
    }

    private static String actor(Authentication authentication) {
        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof LoadUpUser user)
                || user.getUserId() == null
                || user.getUserId().isBlank()) {
            throw new CommonException(TransferResultCodeEnum.AUTHENTICATED_USER_IS_REQUIRED);
        }
        return user.getUserId();
    }

    private static boolean admin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_SUPER_ADMIN".equals(authority.getAuthority()));
    }

    @GetMapping("/import-settings")
    @Operation(summary = "Get import source limits and direct upload availability")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<TransferTaskFacade.ImportSettings> importSettings() {
        return SuccessResponse.of(service.importSettings());
    }

    @PostMapping("/imports")
    @Operation(summary = "Submit an import using a file ID or a completed direct upload")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<TransferViewDTO> submitImport(
            @RequestBody TransferTaskSubmitCommand request, Authentication authentication) {
        if (request == null) {
            throw new CommonException(TransferResultCodeEnum.REQUEST_IS_REQUIRED);
        }
        return SuccessResponse.of(converter.toView(service.submit(
                actor(authentication),
                TransferKind.IMPORT,
                request.handlerKey(),
                request.sourceFileId(),
                request.sourceUploadToken(),
                request.options())));
    }

    @PostMapping("/exports")
    @Operation(summary = "Submit an export")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<TransferViewDTO> submitExport(
            @RequestBody TransferTaskSubmitCommand request, Authentication authentication) {
        if (request == null) {
            throw new CommonException(TransferResultCodeEnum.REQUEST_IS_REQUIRED);
        }
        return SuccessResponse.of(converter.toView(service.submit(
                actor(authentication),
                TransferKind.EXPORT,
                request.handlerKey(),
                request.sourceFileId(),
                request.sourceUploadToken(),
                request.options())));
    }

    @PostMapping("/list")
    @Operation(summary = "List tasks filtered by kind and status; administrators may select an owner")
    @PreAuthorize("isAuthenticated()")
    public PageResponse<TransferViewDTO> list(
            @RequestBody TransferTaskPageQuery request, Authentication authentication) {
        var result = service.list(actor(authentication), admin(authentication), request);
        return PageResponse.of(result.map(converter::toView));
    }

    @PostMapping("/detail")
    @Operation(summary = "Get task progress and result metadata")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<TransferViewDTO> get(@RequestBody IdQuery request, Authentication authentication) {
        return SuccessResponse.of(
                converter.toView(service.get(request.id(), actor(authentication), admin(authentication))));
    }

    @PostMapping("/result")
    @Operation(summary = "Get the result file reference for download")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<ResultFileDTO> result(@RequestBody IdQuery request, Authentication authentication) {
        TransferTaskDTO task = service.get(request.id(), actor(authentication), admin(authentication));
        if (task.status() != TransferStatus.SUCCEEDED || task.resultFileId() == null) {
            throw new CommonException(TransferResultCodeEnum.TASK_HAS_NO_RESULT_FILE);
        }
        return SuccessResponse.of(
                new ResultFileDTO(task.resultFileId(), "/api/files/" + task.resultFileId() + "/content"));
    }

    public record ReviewCommand(String id, long generation, String evidence, Boolean completed) {}

    @PostMapping("/review")
    @Operation(summary = "Record verified transfer outcome")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public SuccessResponse<TransferViewDTO> review(@RequestBody ReviewCommand request, Authentication authentication) {
        if (request == null || request.completed() == null) {
            throw new CommonException(TransferResultCodeEnum.REQUEST_IS_REQUIRED);
        }
        return SuccessResponse.of(converter.toView(service.resolve(
                request.id(),
                request.generation(),
                actor(authentication),
                admin(authentication),
                request.evidence(),
                request.completed())));
    }

    @PostMapping("/retry")
    @Operation(summary = "Redispatch a queued task or retry a failed task")
    @PreAuthorize("isAuthenticated()")
    public SuccessResponse<TransferViewDTO> retry(
            @RequestBody TransferTaskRetryCommand request, Authentication authentication) {
        return SuccessResponse.of(converter.toView(service.retry(
                request.id(),
                actor(authentication),
                admin(authentication),
                request.sourceFileId(),
                request.sourceUploadToken())));
    }
}
