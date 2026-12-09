CREATE TABLE IF NOT EXISTS push_device (
    id VARCHAR(36) PRIMARY KEY,
    member_id BIGINT NOT NULL,
    platform VARCHAR(8) NOT NULL,
    token VARCHAR(512) NOT NULL,
    session_id VARCHAR(36) NULL,
    KEY idx_push_device_member (member_id),
    CONSTRAINT fk_push_device_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

ALTER TABLE member ADD COLUMN push_preview BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE chat_room_member ADD COLUMN push_muted BOOLEAN NOT NULL DEFAULT FALSE;
