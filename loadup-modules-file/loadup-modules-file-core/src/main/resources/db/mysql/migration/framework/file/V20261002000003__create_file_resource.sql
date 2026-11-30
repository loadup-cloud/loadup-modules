-- PostgreSQL initial schema.

CREATE TABLE file_resource
(
    id             VARCHAR(64)  NOT NULL PRIMARY KEY,

    owner_id       VARCHAR(64)  NOT NULL,
    storage_id     VARCHAR(512) NOT NULL,
    filename       VARCHAR(255) NOT NULL,
    content_type   VARCHAR(255) NOT NULL,
    content_length BIGINT                   NOT NULL,
    provider       VARCHAR(64)  NOT NULL,
    state          VARCHAR(32)  NOT NULL,
    created_at     DATETIME(6) NOT NULL,
    updated_at     DATETIME(6) NOT NULL,
    deleted        BOOLEAN                  NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE UNIQUE INDEX uk_file_resource_storage ON file_resource (provider, storage_id);

CREATE INDEX idx_file_resource_owner ON file_resource (owner_id, state, created_at);

CREATE INDEX idx_file_resource_cleanup ON file_resource (state, updated_at);

CREATE TABLE file_resource_reference
(
    id             VARCHAR(64)  NOT NULL PRIMARY KEY,

    file_id        VARCHAR(64)  NOT NULL,
    reference_type VARCHAR(128) NOT NULL,
    reference_id   VARCHAR(128) NOT NULL,
    created_at     DATETIME(6) NOT NULL,
    updated_at     DATETIME(6) NOT NULL,
    deleted        BOOLEAN                  NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE UNIQUE INDEX uk_file_resource_reference ON file_resource_reference (file_id, reference_type, reference_id);

CREATE INDEX idx_file_resource_reference_target ON file_resource_reference (reference_type, reference_id);
