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
package io.github.loadup.modules.transfer.infrastructure.dataobject;

import io.github.loadup.components.database.dataobject.BaseDO;
import java.time.LocalDateTime;
import org.springframework.data.relational.core.mapping.Table;

/** Persistent transfer task option row. */
@Table("transfer_task_option")
public class TransferTaskOptionRow extends BaseDO {
    private String taskId;
    private String optionName;
    private String optionValue;

    public TransferTaskOptionRow() {}

    public TransferTaskOptionRow(
            String id,
            String taskId,
            String optionName,
            String optionValue,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        setId(id);
        this.taskId = taskId;
        this.optionName = optionName;
        this.optionValue = optionValue;
        setCreatedAt(createdAt);
        setUpdatedAt(updatedAt);
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String value) {
        this.taskId = value;
    }

    public String getOptionName() {
        return optionName;
    }

    public void setOptionName(String value) {
        this.optionName = value;
    }

    public String getOptionValue() {
        return optionValue;
    }

    public void setOptionValue(String value) {
        this.optionValue = value;
    }
}
