-- Keep pre-existing memberships first. Their join times are unknown.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_room_member' AND column_name = 'title_alias'), 'DO 0',
    'ALTER TABLE chat_room_member ADD COLUMN title_alias VARCHAR(80) NULL');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_room_member' AND column_name = 'joined_at'), 'DO 0',
    'ALTER TABLE chat_room_member ADD COLUMN joined_at DATETIME(6) NULL');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
