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
package io.github.loadup.modules.upms.service;

import io.github.loadup.components.testcontainers.annotation.ContainerType;
import io.github.loadup.components.testcontainers.annotation.EnableTestContainers;
import io.github.loadup.modules.upms.TestApplication;
import io.github.loadup.testify.starter.TestifyTest;

@TestifyTest(
        classes = TestApplication.class,
        properties = {
            "loadup.modules.upms.registration.enabled=true",
            "loadup.modules.upms.registration.default-department-id=signup_dept",
            "loadup.modules.upms.registration.default-role-code=SIGNUP_USER",
            "loadup.database.schema=testdb",
            "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
            "spring.sql.init.schema-locations=classpath:schema-test.sql,classpath:db/migration/modules/mysql/upms/V20261002000004__create_upms.sql,classpath:db/sequence/mysql/schema.sql"
        })
@EnableTestContainers(value = ContainerType.MYSQL, reuse = false)
class RegistrationMySqlIT extends RegistrationCases {}
