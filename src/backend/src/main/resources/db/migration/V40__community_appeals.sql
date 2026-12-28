-- One appeal per moderation event. Restoring and then hiding creates a new event.
CREATE TABLE community_case (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    subject_id BIGINT NOT NULL,
    kind VARCHAR(12) NOT NULL,
    target_id BIGINT NOT NULL,
    summary VARCHAR(800) NOT NULL,
    until_at DATETIME NULL,
    active BOOLEAN DEFAULT TRUE,
    state VARCHAR(16) NOT NULL DEFAULT 'open',
    reason VARCHAR(500) NULL,
    reply VARCHAR(500) NULL,
    submitted_at TIMESTAMP NULL,
    reviewed_at TIMESTAMP NULL,
    UNIQUE (kind, target_id, active)
);
CREATE INDEX community_cases_owner ON community_case(subject_id, id);
CREATE INDEX community_cases_queue ON community_case(state, id);

INSERT INTO community_case(subject_id,kind,target_id,summary)
SELECT author_id,'post',id,title FROM community_post WHERE state='hidden';
INSERT INTO community_case(subject_id,kind,target_id,summary)
SELECT author_id,'comment',id,content FROM community_comment WHERE hidden=TRUE;
INSERT INTO community_case(subject_id,kind,target_id,summary,until_at)
SELECT user_id,'mute',user_id,'社区禁言',until_at FROM community_mute WHERE until_at>UTC_TIMESTAMP();
