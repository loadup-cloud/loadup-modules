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
package io.github.loadup.modules.upms.domain.gateway;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.dto.PageQuery;
import io.github.loadup.modules.upms.domain.model.User;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Persistence gateway for user accounts. */
public interface UserGateway {

    /** Save user */
    User save(User user);

    /**
     * Null leaves a field unchanged. Empty real name, email or mobile clears the column.
     * Derive verification flags from stored contacts and their replacements, never from the caller.
     */
    User updateProfile(User changes);

    boolean changePassword(String id, String expectedHash, String newHash);

    boolean recordLoginSuccess(User observed, String ip, LocalDateTime now);

    boolean recordLoginFailure(String id, String expectedHash, int threshold);

    boolean releaseExpiredLock(String id, LocalDateTime observedLockTime);

    boolean lockAccount(String id, LocalDateTime now);

    boolean unlockAccount(String id);

    /** Applies a reset only while the verified email and current password still match. */
    boolean resetPasswordWithVerifiedEmail(String id, String email, String expectedHash, String newHash);

    /** Applies a reset only while the verified mobile and current password still match. */
    boolean resetPasswordWithVerifiedMobile(String id, String mobile, String expectedHash, String newHash);

    /** Lock the user and remove memberships, leader references and bindings before deleting. */
    void deleteById(String id);

    /** Find user by ID */
    Optional<User> findById(String id);

    /** Find user by username */
    Optional<User> findByUsername(String username);

    /** Find user by email */
    Optional<User> findByEmail(String email);

    /** Find user by phone */
    Optional<User> findByMobile(String mobile);

    /** Find users by department ID */
    List<User> findByDeptId(String deptId);

    enum SortField {
        CREATED_AT,
        USERNAME,
        NICKNAME,
        ID
    }

    record Filter(
            String keyword,
            String username,
            String nickname,
            String realName,
            String email,
            String mobile,
            String deptId,
            Short status,
            SortField sort,
            boolean descending) {
        @Override
        public String toString() {
            return "UserFilter[sort=" + sort + ", descending=" + descending + "]";
        }
    }

    PageResult<User> search(PageQuery page, Filter filter);

    /** Check if username exists */
    boolean existsByUsername(String username);

    /** Check if email exists */
    boolean existsByEmail(String email);

    /** Check if mobile exists */
    boolean existsByMobile(String mobile);

    /** Count users by department ID */
    long countByDeptId(String deptId);
}
