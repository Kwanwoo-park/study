-- Historical samples predate the online counter. NULL means no observation, not zero users.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'resource_point' AND column_name = 'peak_online'), 'DO 0',
    'ALTER TABLE resource_point ADD COLUMN peak_online INT NULL');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- The daily aggregates use register_time range predicates. Board and message already have such indexes.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'member' AND column_name = 'register_time')
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'member' AND column_name = 'register_time' AND seq_in_index = 1),
    'CREATE INDEX idx_member_registered ON `member` (register_time)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'comment' AND column_name IN ('register_time', 'board_id')) = 2
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'comment' AND column_name = 'register_time' AND seq_in_index = 1),
    'CREATE INDEX idx_comment_registered ON `comment` (register_time, board_id)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'reply' AND column_name IN ('register_time', 'comment_id')) = 2
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'reply' AND column_name = 'register_time' AND seq_in_index = 1),
    'CREATE INDEX idx_reply_registered ON `reply` (register_time, comment_id)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Use the same index for the pending total and for the newest five rows.
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'report' AND column_name IN ('status', 'register_time', 'id')) = 3
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'report' AND seq_in_index <= 3 GROUP BY index_name
    HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'status,register_time,id'),
    'CREATE INDEX idx_report_pending_recent ON `report` (status, register_time, id)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'system_incident' AND column_name IN ('acknowledged', 'occurred_at', 'id')) = 3
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'system_incident' AND seq_in_index <= 3 GROUP BY index_name
    HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'acknowledged,occurred_at,id'),
    'CREATE INDEX idx_incident_pending_recent ON system_incident (acknowledged, occurred_at, id)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
