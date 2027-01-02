-- NULL on existing read rows means they were read before the first snapshot.
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'notification' AND column_name = 'read_at'), 'DO 0',
    'ALTER TABLE notification ADD COLUMN read_at DATETIME(6) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;
