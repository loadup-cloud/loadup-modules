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

import io.github.loadup.modules.upms.domain.model.Department;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence gateway for departments. */
public interface DepartmentGateway {

    /** Lock the parent and leader, then derive the hierarchy level and insert. */
    Department save(Department department);

    /** Update profile fields only. Null preserves a value, empty contact fields clear it. */
    Department update(Department department);

    /** Lock the hierarchy, reject cycles and move the entire subtree atomically. */
    void move(String id, String parentId);

    /** Lock and delete a department only if it has no users or child departments. */
    void deleteById(String id);

    /** Find department by ID */
    Optional<Department> findById(String id);

    Map<String, String> findNamesByIds(List<String> ids);

    /** Find department by code */
    Optional<Department> findByDeptCode(String deptCode);

    /** Find departments by parent ID */
    List<Department> findByParentId(String parentId);

    /** Find all departments */
    List<Department> findAll();

    /** Find enabled departments */
    List<Department> findAllEnabled();

    /** Find root departments */
    List<Department> findRootDepartments();

    /** Check if department code exists */
    boolean existsByDeptCode(String deptCode);

    /** Check if department has children */
    boolean hasChildren(String deptId);

    /** Check if department has users */
    boolean hasUsers(String deptId);
}
