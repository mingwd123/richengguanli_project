ALTER TABLE community_post ADD COLUMN revision INT NOT NULL DEFAULT 1;
ALTER TABLE community_comment ADD COLUMN reply_to BIGINT NULL;
ALTER TABLE community_comment ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE community_import ADD COLUMN originals TEXT NULL;

CREATE TABLE community_image (
    post_id BIGINT PRIMARY KEY,
    image_data MEDIUMBLOB NOT NULL
);

CREATE TABLE community_report (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    comment_id BIGINT NOT NULL DEFAULT 0,
    reporter_id BIGINT NOT NULL,
    subject_id BIGINT NOT NULL,
    reason VARCHAR(300) NOT NULL,
    evidence TEXT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'pending',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP NULL,
    UNIQUE (reporter_id, post_id, comment_id)
);
CREATE INDEX community_queue ON community_report(state, id);

CREATE TABLE community_mute (
    user_id BIGINT PRIMARY KEY,
    until_at DATETIME NOT NULL
);
CREATE TABLE community_block (
    user_id BIGINT NOT NULL,
    blocked_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, blocked_id)
);
CREATE INDEX community_reverse_block ON community_block(blocked_id, user_id);
