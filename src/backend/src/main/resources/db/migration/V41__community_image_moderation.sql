-- Preserve the visibility of pre-existing images. All new uploads explicitly start pending.
ALTER TABLE community_image ADD COLUMN review_state VARCHAR(16) NOT NULL DEFAULT 'approved';
ALTER TABLE community_image ADD COLUMN review_note VARCHAR(300) NULL;
CREATE INDEX community_image_queue ON community_image(review_state,post_id);

ALTER TABLE community_report ADD COLUMN post_revision INT NULL;
ALTER TABLE community_report ADD COLUMN captured_image BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE community_report ADD COLUMN image_expires_at DATETIME NULL;
CREATE INDEX community_report_snapshot ON community_report(post_id,post_revision,captured_image,image_expires_at);

-- Multiple reports of the same post version share one immutable copy.
CREATE TABLE community_report_image (
    post_id BIGINT NOT NULL,
    revision INT NOT NULL,
    image_data MEDIUMBLOB NOT NULL,
    PRIMARY KEY (post_id,revision)
);
