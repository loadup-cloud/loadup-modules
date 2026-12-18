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

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.client.command.UserPasswordChangeCommand;
import io.github.loadup.modules.upms.client.dto.LoginEntryDTO;
import io.github.loadup.modules.upms.client.dto.SecurityOverviewDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.AccountSecurityFacade;
import io.github.loadup.modules.upms.domain.gateway.LoginLogGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.LoginLog;
import io.github.loadup.modules.upms.domain.model.User;
import java.util.List;
import org.springframework.stereotype.Service;

/** Account security facade exposing overview and login history. */
@Service
public class AccountSecurityService implements AccountSecurityFacade {
    private final UpmsDTOConverter dtoConverter;
    private final UserGateway users;
    private final LoginLogGateway logins;
    private final UserService userService;

    public AccountSecurityService(
            UserGateway users, LoginLogGateway logins, UserService userService, UpmsDTOConverter dtoConverter) {
        this.dtoConverter = dtoConverter;
        this.users = users;
        this.logins = logins;
        this.userService = userService;
    }

    private static String requiredUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new CommonException(UpmsResultCodeEnum.USERID_IS_REQUIRED);
        }
        return userId;
    }

    public SecurityOverviewDTO overview(String userId) {
        User user = users.findById(requiredUser(userId))
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND_BBCDE8));
        return dtoConverter.toSecurityOverview(user);
    }

    public PageDTO<LoginEntryDTO> loginHistory(String userId, int page, int size) {
        PageQuery.normalized(page, size, UpmsResultCodeEnum.INVALID_PAGE_OR_SIZE_0ED1C1);
        PageResult<LoginLog> result = logins.findByUserId(requiredUser(userId), PageQuery.of(page, size));
        List<LoginEntryDTO> entries =
                result.records().stream().map(dtoConverter::toLoginEntry).toList();
        return PageDTO.of(entries, result.total(), result.page(), result.size());
    }

    public void changePassword(String userId, String oldPassword, String newPassword, String confirmPassword) {
        userService.changePassword(
                new UserPasswordChangeCommand(requiredUser(userId), oldPassword, newPassword, confirmPassword));
    }
}
