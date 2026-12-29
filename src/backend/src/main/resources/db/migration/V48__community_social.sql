ALTER TABLE community_post ADD COLUMN post_kind VARCHAR(16) NOT NULL DEFAULT '动态';
UPDATE community_post SET post_kind='计划' WHERE item_count>0;

CREATE TABLE community_follow (
    follower_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    PRIMARY KEY(follower_id,author_id)
);
CREATE INDEX community_fans ON community_follow(author_id,follower_id);

CREATE TABLE community_profile (
    profile_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    bio VARCHAR(120) NOT NULL
);

INSERT INTO community_profile(user_id,bio) SELECT DISTINCT author_id,'' FROM community_post;

CREATE TABLE community_topic (
    post_id BIGINT NOT NULL,
    topic VARCHAR(24) NOT NULL,
    PRIMARY KEY(post_id,topic)
);
CREATE INDEX community_topic_feed ON community_topic(topic,post_id);

-- Multi-photo posts keep a contact sheet in community_image for review and evidence.
CREATE TABLE community_photo (
    post_id BIGINT NOT NULL,
    position_no INT NOT NULL,
    image_data MEDIUMBLOB NOT NULL,
    PRIMARY KEY(post_id,position_no)
);
