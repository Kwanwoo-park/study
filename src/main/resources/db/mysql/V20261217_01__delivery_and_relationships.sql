-- Check duplicates before deployment. No automatic deletion of relationships.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'favorite' AND index_name = 'uk_favorite_member_board'),
    'DO 0', 'ALTER TABLE `favorite` ADD UNIQUE INDEX uk_favorite_member_board (`member`, board)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'follow' AND index_name = 'uk_follow_pair'),
    'DO 0', 'ALTER TABLE `follow` ADD UNIQUE INDEX uk_follow_pair (follower, `following`)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'kafka_outbox_event' AND column_name = 'dispatch_token'),
    'DO 0', 'ALTER TABLE `kafka_outbox_event` ADD COLUMN dispatch_token VARCHAR(36) NULL');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'board' AND index_name = 'idx_board_feed'),
    'DO 0', 'ALTER TABLE `board` ADD INDEX idx_board_feed (register_time, board_id)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'board' AND index_name = 'idx_board_profile'),
    'DO 0', 'ALTER TABLE `board` ADD INDEX idx_board_profile (member_id, register_time, board_id)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'message' AND index_name = 'idx_message_activity'),
    'DO 0', 'ALTER TABLE `message` ADD INDEX idx_message_activity (register_time, room_id)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'kafka_outbox_event' AND index_name = 'idx_outbox_stream'),
    'DO 0', 'ALTER TABLE `kafka_outbox_event` ADD INDEX idx_outbox_stream (topic, event_key, dead_lettered, id)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;

CREATE TABLE IF NOT EXISTS memo_draft_cleanup (
    id BIGINT NOT NULL PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    due_at TIMESTAMP(6) NOT NULL,
    INDEX idx_memo_cleanup_due (due_at, id)
) ENGINE=InnoDB;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'admin_file' AND index_name = 'idx_admin_file_name'),
    'DO 0', 'ALTER TABLE admin_file ADD INDEX idx_admin_file_name (original_filename, created_at, id)');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;
