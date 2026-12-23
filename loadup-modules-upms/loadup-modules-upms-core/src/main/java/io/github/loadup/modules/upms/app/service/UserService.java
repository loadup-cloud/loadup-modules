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
import io.github.loadup.commons.request.query.IdQuery;
import io.github.loadup.commons.result.PageDTO;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.client.command.UserCreateCommand;
import io.github.loadup.modules.upms.client.command.UserPasswordChangeCommand;
import io.github.loadup.modules.upms.client.command.UserUpdateCommand;
import io.github.loadup.modules.upms.client.dto.RoleDTO;
import io.github.loadup.modules.upms.client.dto.UserDetailDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.PasswordPolicyFacade;
import io.github.loadup.modules.upms.client.facade.UserFacade;
import io.github.loadup.modules.upms.client.query.UserPageQuery;
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.service.ReadBatches;
import io.github.loadup.modules.upms.domain.valueobject.UserStatus;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** User lifecycle facade backed by upms domain services. */
@Service
public class UserService implements UserFacade {
    private final Clock clock;
    private final UpmsDTOConverter dtoConverter;

    private final UserGateway userGateway;
    private final RoleGateway roleGateway;
    private final DepartmentGateway departmentGateway;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyFacade passwordPolicies;

    public UserService(
            UserGateway userGateway,
            RoleGateway roleGateway,
            DepartmentGateway departmentGateway,
            PasswordEncoder passwordEncoder,
            UpmsDTOConverter dtoConverter,
            Clock clock,
            PasswordPolicyFacade passwordPolicies) {
        this.clock = clock;
        this.dtoConverter = dtoConverter;
        this.userGateway = userGateway;
        this.roleGateway = roleGateway;
        this.departmentGateway = departmentGateway;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicies = passwordPolicies;
    }

    private static void rejectMaskedValues(String... values) {
        for (String value : values) {
            if (value != null && value.contains("*")) {
                throw new CommonException(UpmsResultCodeEnum.MASKED_VALUES_CANNOT_BE_SAVED);
            }
        }
    }

    /** Create user */
    @Transactional
    public UserDetailDTO createUser(UserCreateCommand command) {
        if (command == null) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        requireProfileStatus(command.getStatus());
        passwordPolicies.currentPolicy().requireValid(command.getPassword());
        rejectMaskedValues(command.getRealName(), command.getEmail(), command.getMobile());
        // Validate username uniqueness
        if (userGateway.existsByUsername(command.getUsername())) {
            throw new CommonException(UpmsResultCodeEnum.USERNAME_ALREADY_EXISTS);
        }

        // Validate email uniqueness
        if (command.getEmail() != null && userGateway.existsByEmail(command.getEmail())) {
            throw new CommonException(UpmsResultCodeEnum.EMAIL_IS_ALREADY_REGISTERED);
        }

        // Validate phone uniqueness
        if (command.getMobile() != null && userGateway.existsByMobile(command.getMobile())) {
            throw new CommonException(UpmsResultCodeEnum.PHONE_NUMBER_IS_ALREADY_REGISTERED);
        }
        validateDepartment(command.getDeptId());

        // Create user entity
        User user = new User();
        user.setUsername(command.getUsername());
        user.setPassword(passwordEncoder.encode(command.getPassword()));
        user.setNickname(command.getNickname());
        user.setRealName(command.getRealName());
        user.setDeptId(command.getDeptId());
        user.setEmail(command.getEmail());
        user.setMobile(command.getMobile());
        user.setAvatar(command.getAvatar());
        user.setGender(command.getGender());
        user.setBirthday(command.getBirthday());
        user.setStatus(command.getStatus() != null ? command.getStatus() : UserStatus.NORMAL);
        user.setAccountNonExpired(true);
        user.setAccountNonLocked(true);
        user.setCredentialsNonExpired(true);
        user.setEmailVerified(false);
        user.setMobileVerified(false);
        user.setLoginFailCount(0);
        user.setRemark(command.getRemark());
        user.setCreatedBy(command.getCreatedBy());

        user = userGateway.save(user);

        if (command.getRoleIds() != null && !command.getRoleIds().isEmpty()) {
            roleGateway.replaceUserRoles(user.getId(), command.getRoleIds(), List.of(), command.getCreatedBy());
        }

        return convertToDetailDTO(user);
    }

    private static void requireProfileStatus(Short status) {
        if (status != null && status != UserStatus.DISABLED && status != UserStatus.NORMAL) {
            throw new CommonException(UpmsResultCodeEnum.INVALID_USER_STATUS);
        }
    }

    /** Update user */
    @Transactional
    public UserDetailDTO updateUser(UserUpdateCommand command) {
        rejectMaskedValues(command.getRealName(), command.getEmail(), command.getMobile());
        User user = userGateway
                .findById(command.getId())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND));

        User changes = new User();
        changes.setId(user.getId());
        changes.setNickname(command.getNickname());
        changes.setRealName(
                command.getRealName() != null && command.getRealName().isBlank() ? "" : command.getRealName());
        if (command.getDeptId() != null) {
            validateDepartment(command.getDeptId());
            changes.setDeptId(command.getDeptId());
        }

        String email = command.getEmail() == null ? null : command.getEmail().strip();
        if (email != null && (email.isEmpty() || !email.equals(user.getEmail()))) {
            if (!email.isEmpty() && userGateway.existsByEmail(email)) {
                throw new CommonException(UpmsResultCodeEnum.EMAIL_IS_ALREADY_REGISTERED);
            }
            changes.setEmail(email);
        }
        String mobile = command.getMobile() == null ? null : command.getMobile().strip();
        if (mobile != null && (mobile.isEmpty() || !mobile.equals(user.getMobile()))) {
            if (!mobile.isEmpty() && userGateway.existsByMobile(mobile)) {
                throw new CommonException(UpmsResultCodeEnum.PHONE_NUMBER_IS_ALREADY_REGISTERED);
            }
            changes.setMobile(mobile);
        }
        if (command.getAvatar() != null) {
            changes.setAvatar(command.getAvatar());
        }
        if (command.getGender() != null) {
            changes.setGender(command.getGender());
        }
        if (command.getBirthday() != null) {
            changes.setBirthday(command.getBirthday());
        }
        if (command.getStatus() != null && !command.getStatus().equals(user.getStatus())) {
            requireProfileStatus(command.getStatus());
            changes.setStatus(command.getStatus());
        }
        if (command.getRemark() != null) {
            changes.setRemark(command.getRemark());
        }

        changes.setUpdatedBy(command.getUpdatedBy());

        user = userGateway.updateProfile(changes);

        if (command.getRoleIds() != null) {
            roleGateway.replaceUserRoles(
                    user.getId(), command.getRoleIds(), command.getExpectedRoleIds(), command.getUpdatedBy());
        }

        return convertToDetailDTO(user);
    }

    /** Delete user */
    @Transactional
    public void deleteUser(String id) {
        userGateway.deleteById(id);
    }

    private void validateDepartment(String deptId) {
        if (deptId == null
                || deptId.isBlank()
                || departmentGateway
                        .findById(deptId)
                        .filter(Department::isEnabled)
                        .isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_DOES_NOT_EXIST_OR_IS_DISABLED);
        }
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public UserDetailDTO getUserById(IdQuery idQuery) {
        return loadUserDetail(idQuery.id());
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public UserDetailDTO getUserById(String userId) {
        return loadUserDetail(userId);
    }

    private UserDetailDTO loadUserDetail(String userId) {
        User user =
                userGateway.findById(userId).orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND));
        return convertToDetailDTO(user);
    }

    /** Keep count, page and membership reads in one snapshot, even for transactional callers. */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public PageDTO<UserDetailDTO> queryUsers(UserPageQuery query) {
        if (query == null) {
            throw new CommonException(CommonResultCodeEnum.PARAM_ILLEGAL);
        }
        var pagination = query.pagination();
        var status = query.getStatus();
        if (status != null && status != UserStatus.LOCKED) {
            requireProfileStatus(status);
        }
        var sort = switch (query.getSortBy() == null ? "createdAt" : query.getSortBy()) {
            case "createdAt" -> UserGateway.SortField.CREATED_AT;
            case "username" -> UserGateway.SortField.USERNAME;
            case "nickname" -> UserGateway.SortField.NICKNAME;
            case "id" -> UserGateway.SortField.ID;
            default -> throw new CommonException(UpmsResultCodeEnum.UNSUPPORTED_USER_SORT_FIELD_OR_DIRECTION);
        };
        String order = query.getSortOrder() == null ? "DESC" : query.getSortOrder();
        if (!"ASC".equalsIgnoreCase(order) && !"DESC".equalsIgnoreCase(order)) {
            throw new CommonException(UpmsResultCodeEnum.UNSUPPORTED_USER_SORT_FIELD_OR_DIRECTION);
        }
        var filter = new UserGateway.Filter(
                term(query.getKeyword()),
                term(query.getUsername()),
                term(query.getNickname()),
                term(query.getRealName()),
                term(query.getEmail()),
                term(query.getMobile()),
                term(query.getDeptId()),
                status,
                sort,
                "DESC".equalsIgnoreCase(order));
        var page = userGateway.search(pagination, filter);
        return PageDTO.of(assemble(page.records()), page.total(), page.page(), page.size());
    }

    private static String term(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private List<UserDetailDTO> assemble(List<User> users) {
        if (users.isEmpty()) {
            return List.of();
        }
        var userIds = users.stream().map(User::getId).distinct().toList();
        var memberships = new HashMap<String, List<String>>();
        ReadBatches.batches(userIds, ids -> memberships.putAll(roleGateway.findRoleIdsByUserIds(ids)));
        var roleIds = userIds.stream()
                .flatMap(id -> memberships.getOrDefault(id, List.of()).stream())
                .distinct()
                .toList();
        var roles = new HashMap<String, Role>();
        ReadBatches.batches(roleIds, ids -> {
            for (Role role : roleGateway.findByIds(ids)) {
                roles.put(role.getId(), role);
            }
        });
        var deptIds = users.stream()
                .map(User::getDeptId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var names = new HashMap<String, String>();
        ReadBatches.batches(deptIds, ids -> names.putAll(departmentGateway.findNamesByIds(ids)));
        return users.stream()
                .map(user -> {
                    var summaries = memberships.getOrDefault(user.getId(), List.of()).stream()
                            .map(roles::get)
                            .filter(Objects::nonNull)
                            .map(dtoConverter::toRoleSummary)
                            .toList();
                    return dtoConverter.toUser(user, names.get(user.getDeptId()), summaries);
                })
                .toList();
    }

    /** Change user password */
    @Transactional
    public void changePassword(UserPasswordChangeCommand command) {
        if (command == null
                || command.getOldPassword() == null
                || command.getOldPassword().isBlank()
                || command.getNewPassword() == null
                || command.getConfirmPassword() == null) {
            throw new CommonException(UpmsResultCodeEnum.INVALID_PASSWORD_CHANGE_REQUEST);
        }
        passwordPolicies.currentPolicy().requireValid(command.getNewPassword());
        User user = userGateway
                .findById(command.getUserId())
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND));

        if (!user.isActive()) {
            throw new CommonException(UpmsResultCodeEnum.ACCOUNT_IS_NOT_ACTIVE);
        }

        // Verify old password
        if (!passwordEncoder.matches(command.getOldPassword(), user.getPassword())) {
            throw new CommonException(UpmsResultCodeEnum.CURRENT_PASSWORD_IS_INCORRECT);
        }

        // Check new password confirmation
        if (!command.getNewPassword().equals(command.getConfirmPassword())) {
            throw new CommonException(UpmsResultCodeEnum.PASSWORD_CONFIRMATION_DOES_NOT_MATCH);
        }
        if (passwordEncoder.matches(command.getNewPassword(), user.getPassword())) {
            throw new CommonException(UpmsResultCodeEnum.PASSWORD_REUSE_FORBIDDEN);
        }

        if (!userGateway.changePassword(
                user.getId(), user.getPassword(), passwordEncoder.encode(command.getNewPassword()))) {
            throw new CommonException(UpmsResultCodeEnum.CURRENT_PASSWORD_IS_INCORRECT);
        }
    }

    /** Lock user account */
    @Transactional
    public void lockUser(String id) {
        if (!userGateway.lockAccount(id, LocalDateTime.now(clock))) {
            throw new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND);
        }
    }

    /** Unlock user account */
    @Transactional
    public void unlockUser(String id) {
        if (!userGateway.unlockAccount(id)) {
            throw new CommonException(UpmsResultCodeEnum.USER_NOT_FOUND);
        }
    }

    /** Keep association reads in the current read or write transaction. */
    private UserDetailDTO convertToDetailDTO(User user) {
        List<RoleDTO> roles = roleGateway.findByUserId(user.getId()).stream()
                .map(dtoConverter::toRoleSummary)
                .toList();
        String departmentName = user.getDeptId() == null
                ? null
                : departmentGateway
                        .findById(user.getDeptId())
                        .map(Department::getDeptName)
                        .orElse(null);
        return dtoConverter.toUser(user, departmentName, roles);
    }
}
