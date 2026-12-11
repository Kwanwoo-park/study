CREATE TABLE IF NOT EXISTS playground_message (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    display_name VARCHAR(48) NOT NULL,
    body VARCHAR(180) NOT NULL,
    sent_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_playground_message_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
