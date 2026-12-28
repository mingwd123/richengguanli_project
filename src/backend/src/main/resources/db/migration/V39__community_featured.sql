ALTER TABLE community_post ADD COLUMN featured BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX community_featured_feed ON community_post(state, featured, id);
