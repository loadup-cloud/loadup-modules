-- MySQL initial schema.

CREATE TABLE transfer_task
(
    id              VARCHAR(64) NOT NULL PRIMARY KEY,

    owner_id        VARCHAR(64) NOT NULL,
    kind            VARCHAR(16) NOT NULL,
    handler_key     VARCHAR(64) NOT NULL,
    source_file_id  VARCHAR(64),
    result_file_id  VARCHAR(64),
    status          VARCHAR(16) NOT NULL,
    execution_generation BIGINT NOT NULL DEFAULT 0,
    execution_epoch BIGINT NOT NULL DEFAULT 0,
    queue_task_id VARCHAR(64),
    checkpoint TEXT,
    reconciled_at DATETIME(6),
    processed_count BIGINT                  NOT NULL DEFAULT 0,
    total_count     BIGINT                  NOT NULL DEFAULT 0,
    error_message   VARCHAR(500),
    created_at      DATETIME(6) NOT NULL,
    started_at      DATETIME(6),
    finished_at     DATETIME(6),
    updated_at      DATETIME(6) NOT NULL,
    deleted         BOOLEAN                 NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE INDEX idx_transfer_owner ON transfer_task (owner_id, created_at);

CREATE INDEX idx_transfer_status ON transfer_task (status, created_at);

CREATE INDEX idx_transfer_reconcile ON transfer_task (status, updated_at, id);

CREATE TABLE transfer_review (
    task_id VARCHAR(64) NOT NULL,
    generation BIGINT NOT NULL,
    operator_id VARCHAR(64) NOT NULL,
    evidence VARCHAR(500) NOT NULL,
    conclusion VARCHAR(16) NOT NULL,
    reviewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (task_id, generation)
);

CREATE TABLE transfer_task_option
(
    task_id      VARCHAR(64)   NOT NULL,
    option_name  VARCHAR(64)   NOT NULL,
    option_value VARCHAR(1000) NOT NULL,
    id           VARCHAR(64)   NOT NULL PRIMARY KEY,

    created_at   DATETIME(6) NOT NULL,
    updated_at   DATETIME(6) NOT NULL,
    deleted      BOOLEAN                   NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE UNIQUE INDEX uk_transfer_option ON transfer_task_option (task_id, option_name);
