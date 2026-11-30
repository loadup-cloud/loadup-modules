CREATE TABLE form_field
(
    id             VARCHAR(36) PRIMARY KEY,
    namespace      VARCHAR(64) NOT NULL,
    field_key      VARCHAR(64) NOT NULL,
    value_type     VARCHAR(16) NOT NULL,
    multiple       BOOLEAN     NOT NULL,
    value_set_code VARCHAR(255),
    unit           VARCHAR(64),
    system_owned   BOOLEAN     NOT NULL,
    CONSTRAINT uk_form_field_key UNIQUE (namespace, field_key)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_field_version
(
    id         VARCHAR(36) PRIMARY KEY,
    field_id VARCHAR(36) NOT NULL,
    version_no INTEGER     NOT NULL CHECK (version_no > 0),
    definition LONGTEXT        NOT NULL,
    CONSTRAINT uk_form_field_version UNIQUE (field_id, version_no),
    FOREIGN KEY (field_id) REFERENCES form_field (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_definition_version
(
    id          VARCHAR(36) PRIMARY KEY,
    namespace   VARCHAR(64) NOT NULL,
    kind        VARCHAR(16) NOT NULL CHECK (kind IN ('GROUP', 'TEMPLATE')),
    code        VARCHAR(64) NOT NULL,
    version_no  INTEGER     NOT NULL CHECK (version_no > 0),
    status      VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    row_version BIGINT      NOT NULL CHECK (row_version > 0),
    definition  LONGTEXT        NOT NULL,
    CONSTRAINT uk_form_definition_version UNIQUE (namespace, kind, code, version_no)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_release
(
    id                  VARCHAR(36) PRIMARY KEY,
    template_version_id VARCHAR(36) NOT NULL UNIQUE,
    snapshot            LONGTEXT        NOT NULL,
    schema_hash         CHAR(64)    NOT NULL,
    published_at        TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (template_version_id) REFERENCES form_definition_version (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_instance
(
    id           VARCHAR(36) PRIMARY KEY,
    release_id VARCHAR(36)  NOT NULL,
    namespace    VARCHAR(64)  NOT NULL,
    actor        VARCHAR(256) NOT NULL,
    start_key    VARCHAR(128) NOT NULL,
    submit_key   VARCHAR(128),
    row_version  BIGINT       NOT NULL CHECK (row_version > 0),
    created_at   TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    submitted_at TIMESTAMP(6),
    CONSTRAINT uk_form_instance_start UNIQUE (namespace, actor, start_key),
    CHECK ((submit_key IS NULL) = (submitted_at IS NULL)),
    FOREIGN KEY (release_id) REFERENCES form_release (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_instance_item
(
    instance_id VARCHAR(36)  NOT NULL,
    item_key    VARCHAR(128) NOT NULL,
    PRIMARY KEY (instance_id, item_key),
    FOREIGN KEY (instance_id) REFERENCES form_instance (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE form_instance_value
(
    instance_id      VARCHAR(36)  NOT NULL,
    item_key         VARCHAR(128) NOT NULL,
    field_version_id VARCHAR(36)  NOT NULL,
    value_json       LONGTEXT         NOT NULL,
    value_origin     VARCHAR(24)  NOT NULL,
    PRIMARY KEY (instance_id, item_key, field_version_id),
    FOREIGN KEY (instance_id, item_key) REFERENCES form_instance_item (instance_id, item_key),
    FOREIGN KEY (field_version_id) REFERENCES form_field_version (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
