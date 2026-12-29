CREATE TABLE execution_sheet (
    target_kind VARCHAR(16) NOT NULL,
    target_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    notes TEXT NOT NULL,
    steps_json MEDIUMTEXT NOT NULL,
    PRIMARY KEY (target_kind, target_id, user_id)
);

CREATE TABLE execution_round (
    target_kind VARCHAR(16) NOT NULL,
    target_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    started_ms BIGINT NOT NULL,
    minutes INT NOT NULL,
    PRIMARY KEY (target_kind, target_id, user_id, started_ms)
);
