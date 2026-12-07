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

CREATE TABLE file_upload
(
    id             VARCHAR(64) NOT NULL PRIMARY KEY,
    owner_id       VARCHAR(64) NOT NULL,
    filename       VARCHAR(255) NOT NULL,
    content_type   VARCHAR(255) NOT NULL,
    file_size      BIGINT NOT NULL,
    multipart_id   VARCHAR(1024),
    expires_at_ms  BIGINT NOT NULL,
    status         VARCHAR(16) NOT NULL,
    reference_type VARCHAR(64),
    reference_id   VARCHAR(128),
    retry_at       TIMESTAMP(6),
    maintenance_token VARCHAR(36),
    maintenance_until TIMESTAMP(6),
    temp_cleaned   BOOLEAN NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMP(6) NOT NULL,
    updated_at     TIMESTAMP(6) NOT NULL,
    deleted        BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE INDEX idx_file_upload_queue ON file_upload (status, deleted, retry_at, updated_at);
CREATE INDEX idx_file_upload_expiry ON file_upload (temp_cleaned, deleted, expires_at_ms);
CREATE INDEX idx_file_upload_reference ON file_upload (owner_id, reference_type, reference_id);
