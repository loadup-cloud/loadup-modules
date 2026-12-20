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

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.upms.app.converter.UpmsDTOConverter;
import io.github.loadup.modules.upms.client.command.DepartmentCreateCommand;
import io.github.loadup.modules.upms.client.command.DepartmentUpdateCommand;
import io.github.loadup.modules.upms.client.dto.DepartmentDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.facade.DepartmentFacade;
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.User;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Department management facade backed by upms domain services. */
@Service
public class DepartmentService implements DepartmentFacade {
    private final UpmsDTOConverter dtoConverter;

    private final DepartmentGateway departmentGateway;
    private final UserGateway userGateway;

    public DepartmentService(
            DepartmentGateway departmentGateway, UserGateway userGateway, UpmsDTOConverter dtoConverter) {
        this.dtoConverter = dtoConverter;
        this.departmentGateway = departmentGateway;
        this.userGateway = userGateway;
    }

    /** Create department */
    @Transactional
    public DepartmentDTO createDepartment(DepartmentCreateCommand command) {
        // Validate department code uniqueness
        if (departmentGateway.existsByDeptCode(command.getDeptCode())) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CODE_ALREADY_EXISTS);
        }

        Department department = new Department();
        department.setParentId(command.getParentId());
        department.setDeptName(command.getDeptName());
        department.setDeptCode(command.getDeptCode());
        department.setSortOrder(command.getSortOrder());
        department.setLeaderUserId(command.getLeaderUserId());
        department.setMobile(command.getMobile());
        department.setEmail(command.getEmail());
        department.setStatus(command.getStatus() != null ? command.getStatus() : (short) 1);
        department.setRemark(command.getRemark());
        department.setCreatedBy(command.getCreatedBy());

        department = departmentGateway.save(department);

        return convertToDTO(department);
    }

    /** Update department */
    @Transactional
    public DepartmentDTO updateDepartment(DepartmentUpdateCommand command) {
        var changes = new Department();
        changes.setId(command.getId());
        changes.setDeptName(command.getDeptName());
        changes.setSortOrder(command.getSortOrder());
        changes.setLeaderUserId(command.getLeaderUserId());
        changes.setMobile(command.getMobile());
        changes.setEmail(command.getEmail());
        changes.setStatus(command.getStatus());
        changes.setRemark(command.getRemark());
        changes.setUpdatedBy(command.getUpdatedBy());
        return convertToDTO(departmentGateway.update(changes));
    }

    /** Delete department */
    @Transactional
    public void deleteDepartment(String id) {
        departmentGateway.deleteById(id);
    }

    /** Get department by ID */
    public DepartmentDTO getDepartmentById(String id) {
        Department department = departmentGateway
                .findById(id)
                .orElseThrow(() -> new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND));
        return convertToDTO(department);
    }

    /** Get all departments as tree */
    public List<DepartmentDTO> getDepartmentTree() {
        return buildDepartmentTree(null);
    }

    public DepartmentDTO getDepartmentTreeById(String id) {
        if (id == null) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND);
        }
        return buildDepartmentTree(id).getFirst();
    }

    @Transactional
    public void moveDepartment(String deptId, String newParentId) {
        if (deptId.equals(newParentId)) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CANNOT_BE_ITS_OWN_PARENT);
        }
        departmentGateway.move(deptId, newParentId == null ? "0" : newParentId);
    }

    /** Convert Department entity to DepartmentDTO */
    private DepartmentDTO convertToDTO(Department department) {
        String leaderName = department.getLeaderUserId() == null
                ? null
                : userGateway
                        .findById(department.getLeaderUserId())
                        .map(User::getUsername)
                        .orElse(null);
        return dtoConverter.toDepartment(department, leaderName);
    }

    // Use one snapshot and traverse iteratively, including when a subtree is requested directly.
    private List<DepartmentDTO> buildDepartmentTree(String id) {
        var all = departmentGateway.findAll();
        var children = new HashMap<String, List<Department>>();
        var roots = new ArrayList<DepartmentDTO>();
        for (var department : all) {
            if (id == null ? department.isRoot() : id.equals(department.getId())) {
                roots.add(convertToDTO(department));
            }
            if (!department.isRoot()) {
                children.computeIfAbsent(department.getParentId(), ignored -> new ArrayList<>())
                        .add(department);
            }
        }
        if (id != null && roots.isEmpty()) {
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_NOT_FOUND);
        }
        var queue = new ArrayDeque<>(roots);
        var visited = new HashSet<String>();
        while (!queue.isEmpty()) {
            var parent = queue.removeFirst();
            if (!visited.add(parent.getId())) {
                throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CYCLE);
            }
            var entries = children.get(parent.getId());
            if (entries != null) {
                var nested = entries.stream().map(this::convertToDTO).toList();
                parent.setChildren(nested);
                queue.addAll(nested);
            }
        }
        if (id == null && visited.size() != all.size()) {
            var ids = new HashSet<String>();
            all.forEach(department -> ids.add(department.getId()));
            if (!ids.containsAll(children.keySet())) {
                throw new CommonException(UpmsResultCodeEnum.PARENT_DEPARTMENT_NOT_FOUND);
            }
            throw new CommonException(UpmsResultCodeEnum.DEPARTMENT_CYCLE);
        }
        return roots;
    }
}
