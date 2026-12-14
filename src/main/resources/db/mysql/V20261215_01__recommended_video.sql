CREATE TABLE IF NOT EXISTS recommended_video (
    id INT NOT NULL PRIMARY KEY,
    url VARCHAR(2048) NOT NULL,
    CONSTRAINT ck_recommended_video_slot CHECK (id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
