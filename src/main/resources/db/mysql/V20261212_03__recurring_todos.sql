CREATE TABLE IF NOT EXISTS todo_series (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    content VARCHAR(255) NOT NULL,
    source_url VARCHAR(500) NULL,
    frequency VARCHAR(10) NOT NULL,
    next_due DATE NULL,
    KEY idx_todo_series_due (next_due, id),
    CONSTRAINT fk_todo_series_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @todo_changes = CONCAT_WS(', ',
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'todo' AND column_name = 'series_id'),
       NULL, 'ADD COLUMN series_id BIGINT NULL'),
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'todo' AND column_name = 'scheduled_for'),
       NULL, 'ADD COLUMN scheduled_for DATE NULL'),
    IF(EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
               AND table_name = 'todo' AND index_name = 'uk_todo_occurrence'),
       NULL, 'ADD UNIQUE KEY uk_todo_occurrence (series_id, scheduled_for)'),
    IF(EXISTS (SELECT 1 FROM information_schema.key_column_usage WHERE table_schema = DATABASE()
               AND table_name = 'todo' AND column_name = 'series_id' AND referenced_table_name = 'todo_series'),
       NULL, 'ADD CONSTRAINT fk_todo_series FOREIGN KEY (series_id) REFERENCES todo_series(id) ON DELETE CASCADE')
);
SET @todo_ddl = IF(@todo_changes = '', 'DO 0', CONCAT('ALTER TABLE todo ', @todo_changes));
PREPARE todo_stmt FROM @todo_ddl;
EXECUTE todo_stmt;
DEALLOCATE PREPARE todo_stmt;
