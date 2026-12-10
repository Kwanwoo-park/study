CREATE TABLE IF NOT EXISTS playground_avatar (
    member_id BIGINT NOT NULL PRIMARY KEY,
    skin_tone INT NOT NULL,
    hair_style INT NOT NULL,
    hair_color INT NOT NULL,
    top_style INT NOT NULL,
    bottom_style INT NOT NULL,
    shoe_color INT NOT NULL,
    accessory INT NOT NULL,
    CONSTRAINT fk_playground_avatar_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
