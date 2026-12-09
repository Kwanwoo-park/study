ALTER TABLE board
    ADD COLUMN publish_id VARCHAR(36) NULL,
    ADD CONSTRAINT uk_board_member_publish_id UNIQUE (member_id, publish_id);
