CREATE TABLE community_folder (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(24) NOT NULL,
    UNIQUE(user_id, name)
);
ALTER TABLE community_reaction ADD COLUMN folder_id BIGINT;
CREATE INDEX community_folder_posts ON community_reaction(user_id,kind,folder_id,post_id);

CREATE TABLE community_message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sender_id BIGINT NOT NULL,
    recipient_id BIGINT NOT NULL,
    content VARCHAR(1000) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX community_sent_messages ON community_message(sender_id,recipient_id,id);
CREATE INDEX community_received_messages ON community_message(recipient_id,sender_id,id);
