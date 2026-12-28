CREATE TABLE community_setting (
    id BIGINT PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE
);
INSERT INTO community_setting(id, enabled) VALUES (1, FALSE);

CREATE TABLE community_post (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    author_id BIGINT NOT NULL,
    title VARCHAR(80) NOT NULL,
    content TEXT NOT NULL,
    category VARCHAR(20) NOT NULL,
    plan_json TEXT NOT NULL,
    item_count INT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'published',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX community_feed ON community_post(state, id);
CREATE INDEX community_author ON community_post(author_id, state, id);

CREATE TABLE community_reaction (
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    kind VARCHAR(12) NOT NULL,
    PRIMARY KEY(post_id, kind, user_id)
);
CREATE INDEX community_saved ON community_reaction(user_id, kind, post_id);

CREATE TABLE community_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    content VARCHAR(800) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX community_discussion ON community_comment(post_id, id);

-- Independent personal copies survive moderation and withdrawal.
CREATE TABLE community_import (
    user_id BIGINT NOT NULL,
    post_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    schedule_ids TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(user_id, post_id, start_date)
);
