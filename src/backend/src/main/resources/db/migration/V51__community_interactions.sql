ALTER TABLE community_profile ADD COLUMN show_challenges BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification ADD COLUMN community_actor_id BIGINT;
ALTER TABLE notification ADD COLUMN community_comment_id BIGINT;
ALTER TABLE notification ADD COLUMN community_event_key VARCHAR(80);
CREATE UNIQUE INDEX community_event_once ON notification(community_event_key);
