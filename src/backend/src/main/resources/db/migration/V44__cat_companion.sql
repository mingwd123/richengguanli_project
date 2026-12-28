CREATE TABLE cat_companion (
  user_id BIGINT NOT NULL PRIMARY KEY,
  nickname VARCHAR(48) NOT NULL DEFAULT '黛黛',
  coat VARCHAR(12) NOT NULL DEFAULT 'ginger',
  accessory VARCHAR(12) NOT NULL DEFAULT 'scarf',
  visits INT NOT NULL DEFAULT 0,
  last_visit DATE NULL
);
