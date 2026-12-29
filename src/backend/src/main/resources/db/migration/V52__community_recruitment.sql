CREATE TABLE community_recruitment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL,
    publisher_id BIGINT NOT NULL,
    title VARCHAR(60) NOT NULL,
    description VARCHAR(600) NOT NULL,
    capacity INT NOT NULL,
    admitted INT NOT NULL DEFAULT 0,
    accepting BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX recruit_open ON community_recruitment(team_id,accepting);
CREATE TABLE community_application (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recruitment_id BIGINT NOT NULL,
    applicant_id BIGINT NOT NULL,
    message VARCHAR(240) NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'pending',
    reviewer_id BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at DATETIME,
    UNIQUE(recruitment_id,applicant_id)
);
CREATE INDEX recruit_applicant ON community_application(applicant_id,recruitment_id);
