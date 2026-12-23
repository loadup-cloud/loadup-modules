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
import io.github.loadup.commons.log.LogUtil;
import io.github.loadup.modules.upms.app.autoconfigure.RegistrationProperties;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.LoginStrategyManager;
import io.github.loadup.modules.upms.app.strategy.LoginType;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.command.UserLoginCommand;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.dto.AuthenticatedUserDTO;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.AuthenticationFacade;
import io.github.loadup.modules.upms.client.facade.PasswordPolicyFacade;
import io.github.loadup.modules.upms.client.facade.UserFacade;
import io.github.loadup.modules.upms.domain.gateway.LoginLogGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.LoginLog;
import io.github.loadup.modules.upms.domain.model.User;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Authentication facade for login and registration. */
@Service
public class AuthenticationService implements AuthenticationFacade {
    private final Clock clock;
    private final UpmsDTOConverter dtoConverter;

    private final UserGateway userGateway;
    private final RoleGateway roleGateway;
    private final LoginLogGateway loginLogGateway;
    private final RegistrationProperties registration;
    private final ObjectProvider<Validator> validator;
    private final PasswordPolicyFacade passwordPolicies;
    private final LoginStrategyManager loginStrategyManager;
    private final UserFacade userService;

    public AuthenticationService(
            UserGateway userGateway,
            RoleGateway roleGateway,
            LoginLogGateway loginLogGateway,
            RegistrationProperties registration,
            ObjectProvider<Validator> validator,
            LoginStrategyManager loginStrategyManager,
            UserFacade userService,
            UpmsDTOConverter dtoConverter,
            Clock clock,
            PasswordPolicyFacade passwordPolicies) {
        this.clock = clock;
        this.dtoConverter = dtoConverter;
        this.userGateway = userGateway;
        this.roleGateway = roleGateway;
        this.loginLogGateway = loginLogGateway;
        this.registration = registration;
        this.validator = validator;
        this.passwordPolicies = passwordPolicies;
        this.loginStrategyManager = loginStrategyManager;
        this.userService = userService;
    }

    /** User login */
    @Override
    public AuthenticatedUserDTO login(UserLoginCommand command) {
        try {

            LoginCredentials credentials = buildLoginCredentials(command);

            String loginType =
                    StringUtils.isNotBlank(command.getLoginType()) ? command.getLoginType() : LoginType.PASSWORD;

            LogUtil.info(
                    AuthenticationService.class,
                    "用户 {} 尝试使用 {} 方式登录",
                    credentials.getUsername() != null ? credentials.getUsername() : credentials.getMobile(),
                    loginType);

            AuthenticatedUserDTO authenticatedUser =
                    loginStrategyManager.getStrategy(loginType).authenticate(credentials);

            User user = userGateway
                    .findById(authenticatedUser.getUserId())
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND));

            recordLoginSuccess(user, command, loginType);

            return authenticatedUser;

        } catch (Exception e) {

            recordLoginFailure(
                    command,
                    e.getMessage(),
                    StringUtils.isNotBlank(command.getLoginType()) ? command.getLoginType() : LoginType.PASSWORD);
            throw e;
        }
    }

    private LoginCredentials buildLoginCredentials(UserLoginCommand command) {
        return dtoConverter.toCredentials(command);
    }

    /** User register */
    @Transactional
    @Override
    public UserDetailDTO register(UserRegisterCommand command) {
        if (!registration.enabled()) {
            throw new CommonException(UpmsResultCodeEnum.REGISTRATION_DISABLED);
        }
        if (command == null) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        passwordPolicies.currentPolicy().requireValid(command.password());
        if (!validator.getObject().validate(command).isEmpty()) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        var create = new UserCreateCommand();
        create.setUsername(command.username());
        create.setPassword(command.password());
        create.setNickname(command.nickname() == null ? command.username() : command.nickname());
        create.setDeptId(registration.defaultDepartmentId());
        create.setEmail(command.email());
        create.setMobile(command.mobile());
        create.setCreatedBy("0");
        if (registration.defaultRoleCode() != null) {
            var role = roleGateway
                    .findByRoleCode(registration.defaultRoleCode())
                    .filter(value -> registration.defaultRoleCode().equals(value.getRoleCode()))
                    .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.ROLE_NOT_FOUND));
            // The membership write locks the role and checks its current status in this transaction.
            create.setRoleIds(List.of(role.getId()));
        }
        return userService.createUser(create);
    }

    /** Record login success */
    private void recordLoginSuccess(User user, UserLoginCommand command, String loginType) {
        LoginLog loginLog = new LoginLog();
        loginLog.setUserId(user.getId());
        loginLog.setUsername(user.getUsername());
        loginLog.setLoginTime(LocalDateTime.ofInstant(clock.instant(), clock.getZone()));
        loginLog.setIpAddress(command.getIpAddress());
        loginLog.setLoginStatus((short) 1);
        loginLog.setLoginMessage("登录成功");
        loginLog.setLoginType(loginType);
        loginLog.setProvider(command.getProvider());

        loginLogGateway.save(loginLog);
    }

    /** Record login failure */
    private void recordLoginFailure(UserLoginCommand command, String message, String loginType) {
        LoginLog loginLog = new LoginLog();
        String loginIdentity = command.getUsername() != null ? command.getUsername() : command.getMobile();
        if (loginIdentity == null) {
            loginIdentity = command.getEmail();
        }
        loginLog.setUsername(loginIdentity != null ? loginIdentity : "unknown");
        if (command.getUsername() != null) {
            userGateway.findByUsername(command.getUsername()).ifPresent(user -> loginLog.setUserId(user.getId()));
        }
        loginLog.setLoginTime(LocalDateTime.ofInstant(clock.instant(), clock.getZone()));
        loginLog.setIpAddress(command.getIpAddress());
        loginLog.setLoginStatus((short) 0);
        loginLog.setLoginMessage(message);
        loginLog.setLoginType(loginType);
        loginLog.setProvider(command.getProvider());

        loginLogGateway.save(loginLog);
    }
}
