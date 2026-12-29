CREATE TABLE community_challenge_member (
    user_id BIGINT NOT NULL,
    challenge_id INT NOT NULL,
    joined_on DATE NOT NULL,
    state VARCHAR(12) NOT NULL DEFAULT 'active',
    PRIMARY KEY(user_id, challenge_id)
);
CREATE INDEX challenge_participants ON community_challenge_member(challenge_id,state);

CREATE TABLE community_checkin (
    user_id BIGINT NOT NULL,
    challenge_id INT NOT NULL,
    local_day DATE NOT NULL,
    note VARCHAR(240) NOT NULL DEFAULT '',
    source VARCHAR(12) NOT NULL,
    PRIMARY KEY(user_id,challenge_id,local_day)
);

CREATE TABLE community_challenge_schedule (
    schedule_id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    challenge_id INT NOT NULL
);
CREATE INDEX challenge_schedule_owner ON community_challenge_schedule(user_id,challenge_id);
