-- Personal organizer. Safe after Hibernate schema update.

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'notification' AND column_name = 'target_id'), 'DO 0',
    'ALTER TABLE notification ADD COLUMN target_id VARCHAR(80)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'member' AND column_name = 'quiet_start'), 'DO 0',
    'ALTER TABLE member ADD COLUMN quiet_start VARCHAR(5)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'member' AND column_name = 'quiet_end'), 'DO 0',
    'ALTER TABLE member ADD COLUMN quiet_end VARCHAR(5)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_room_member' AND column_name = 'placement'), 'DO 0',
    'ALTER TABLE chat_room_member ADD COLUMN placement VARCHAR(10)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_room_member' AND column_name = 'bypass_quiet'), 'DO 0',
    'ALTER TABLE chat_room_member ADD COLUMN bypass_quiet BOOLEAN NOT NULL DEFAULT FALSE');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'room' AND column_name = 'notice_id'), 'DO 0',
    'ALTER TABLE room ADD COLUMN notice_id VARCHAR(80)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_poll' AND column_name = 'creator_id'), 'DO 0',
    'ALTER TABLE chat_poll ADD COLUMN creator_id BIGINT');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_poll' AND column_name = 'meeting_at'), 'DO 0',
    'ALTER TABLE chat_poll ADD COLUMN meeting_at DATETIME(6)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_poll' AND column_name = 'chosen_option'), 'DO 0',
    'ALTER TABLE chat_poll ADD COLUMN chosen_option INT');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'board_bookmark' AND column_name = 'folder'), 'DO 0',
    'ALTER TABLE board_bookmark ADD COLUMN folder VARCHAR(40)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'todo' AND column_name = 'remind_at'), 'DO 0',
    'ALTER TABLE todo ADD COLUMN remind_at DATETIME(6)');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

CREATE TABLE IF NOT EXISTS trashed_memo (
    id BIGINT PRIMARY KEY, owner_id BIGINT NOT NULL, title VARCHAR(120) NOT NULL, content LONGTEXT NOT NULL,
    pinned BOOLEAN NOT NULL, color VARCHAR(20), expires_at DATETIME(6) NOT NULL,
    INDEX idx_trashed_memo_expiry (expires_at),
    CONSTRAINT fk_trash_owner FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS scheduled_chat (
    id VARCHAR(36) PRIMARY KEY, owner_id BIGINT NOT NULL, room_code VARCHAR(128) NOT NULL,
    body VARCHAR(255), send_at DATETIME(6), attempts INT NOT NULL, failed BOOLEAN NOT NULL,
    INDEX idx_scheduled_chat_send (send_at),
    CONSTRAINT fk_scheduled_owner FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'push_device' AND column_name = 'supports_actions'), 'DO 0',
    'ALTER TABLE push_device ADD COLUMN supports_actions BOOLEAN NOT NULL DEFAULT FALSE');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;
