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
package io.github.loadup.modules.transfer.test;

import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(
        classes = TransferClaimCases.Application.class,
        properties = {
            "loadup.database.schema=testdb",
            "spring.flyway.locations=classpath:db/migration/modules/mysql/transfer"
        })
@EnableTestContainers(value = ContainerType.MYSQL, reuse = false)
class TransferClaimMySqlIT extends TransferClaimCases {
    @Autowired
    TransferClaimMySqlIT(TransferGateway gateway, PlatformTransactionManager transactions, JdbcTemplate jdbc) {
        super(gateway, transactions, jdbc);
    }
}
