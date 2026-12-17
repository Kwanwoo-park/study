SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'recommended_video' AND column_name = 'duration_seconds'),
    'DO 0', 'ALTER TABLE recommended_video ADD COLUMN duration_seconds INT NULL');
PREPARE change_stmt FROM @ddl;
EXECUTE change_stmt;
DEALLOCATE PREPARE change_stmt;
