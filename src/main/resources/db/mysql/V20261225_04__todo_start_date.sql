SET @todo_start_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'todo' AND column_name = 'start_date'), 'DO 0',
    'ALTER TABLE todo ADD COLUMN start_date DATE NULL');
PREPARE todo_start_change FROM @todo_start_sql;
EXECUTE todo_start_change;
DEALLOCATE PREPARE todo_start_change;
