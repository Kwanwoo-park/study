-- This file only prints SQL. Supply @retire as a comma-separated list of reviewed names.
-- Use mysql --batch --raw --skip-column-names. Review the generated batch before running it.
-- Pin the output to the server and database that produced it. Identifiers are fixed literals.
SET @study_schema_ok = (
    SELECT COUNT(*) = 4 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND (table_name, column_name) IN (
        ('member','member_id'), ('board','board_id'), ('room','id'), ('todo','id')
    )
);

-- Lock a single table at a time. Check its shape, dependencies and rows AFTER acquiring the lock.
-- Run in a fresh mysql batch session without --force, so a failed LOCK aborts the batch.
SET @study_template = '
SET SESSION lock_wait_timeout = 5;
SET @study_decision = ''NOT_CHECKED'';
LOCK TABLES `{table}` WRITE;
SET @study_decision = CASE
  WHEN NOT (HEX(DATABASE()) <=> ''{schema_hex}'') OR HEX(@@server_uuid) <> ''{server_hex}''
    THEN ''WRONG_DATABASE''
  WHEN @@session.foreign_key_checks <> 1 THEN ''FK_CHECKS_DISABLED''
  WHEN NOT EXISTS (SELECT 1 FROM information_schema.tables
                   WHERE table_schema = DATABASE() AND CAST(table_name AS BINARY) = ''{table}''
                     AND table_type = ''BASE TABLE'' AND engine = ''InnoDB'')
    THEN ''UNEXPECTED_TABLE''
  WHEN NOT ((SELECT GROUP_CONCAT(column_name ORDER BY CAST(column_name AS BINARY))
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = ''{table}'') <=> ''{columns}'')
    THEN ''SCHEMA_CHANGED''
  WHEN EXISTS (SELECT 1 FROM information_schema.key_column_usage
               WHERE referenced_table_schema = DATABASE() AND referenced_table_name = ''{table}'')
    THEN ''REFERENCED_BY_FK''
  WHEN EXISTS (SELECT 1 FROM information_schema.key_column_usage
               WHERE table_schema = DATABASE() AND table_name = ''{table}'' AND referenced_table_name IS NOT NULL
                 AND NOT (referenced_table_schema = DATABASE() AND
                          CONCAT(column_name, ''>'', referenced_table_name, ''.'', referenced_column_name) = ''{parent}''))
    THEN ''UNEXPECTED_FK''
  WHEN EXISTS (SELECT 1 FROM information_schema.view_table_usage
               WHERE table_schema = DATABASE() AND table_name = ''{table}'')
    THEN ''REFERENCED_BY_VIEW''
  WHEN EXISTS (SELECT 1 FROM information_schema.triggers
               WHERE event_object_schema = DATABASE() AND event_object_table = ''{table}'')
    THEN ''HAS_TRIGGER''
  WHEN EXISTS (SELECT 1 FROM `{table}`) THEN ''HAS_ROWS''
  ELSE ''DROP_EMPTY''
END;
SET @study_ddl = IF(@study_decision = ''DROP_EMPTY'', ''DROP TABLE `{table}`'', ''DO 0'');
PREPARE study_ddl FROM @study_ddl;
EXECUTE study_ddl;
DEALLOCATE PREPARE study_ddl;
UNLOCK TABLES;
SELECT ''{table}'' AS retired_table, @study_decision AS decision;
';

-- Match the entire set of column names, regardless of Hibernate's column ordering.
-- The script uses only the validated names below. No command is constructed from @retire.
SET SESSION group_concat_max_len = 16384;
WITH retired AS (
    SELECT 'login_ip_attempt' AS n, 'failed_attempts,ip_address' AS shape, '' AS parent_fk
    UNION ALL SELECT 'client_error_ip_attempt', 'comparison_at,ip_address,last_error_at,last_error_path,last_error_status', ''
    UNION ALL SELECT 'ip', 'ip,ip_id,member_id', ''
    UNION ALL SELECT 'book', 'author,bnum,borw,bsort,cond,id,publisher,ssort,title', ''
    UNION ALL SELECT 'book_borrow', 'bnum,email,id,mid,name,title', ''
    UNION ALL SELECT 'image_cleanup_task', 'attempt_count,created_at,id,image_url,last_error', ''
    UNION ALL SELECT 'diary_todo', 'completed,content,diary_id,id,todo_order', 'diary_id>diary.id'
    UNION ALL SELECT 'book_review', 'author_member_id,book_author,book_review_id,book_title,content,finished_date,rating,register_time,review_title,update_time', 'author_member_id>member.member_id'
    UNION ALL SELECT 'game_score', 'game,id,member_id,score', 'member_id>member.member_id'
    UNION ALL SELECT 'weekly_game_score', 'game,id,member_id,score,week_start', 'member_id>member.member_id'
), candidates AS (
    SELECT r.n, r.shape, r.parent_fk,
           GROUP_CONCAT(c.column_name ORDER BY CAST(c.column_name AS BINARY)) AS actual_shape
    FROM retired r
    JOIN information_schema.tables t ON t.table_schema = DATABASE()
        AND CAST(t.table_name AS BINARY) = CAST(r.n AS BINARY) AND t.table_type = 'BASE TABLE' AND t.engine = 'InnoDB'
    JOIN information_schema.columns c ON c.table_schema = t.table_schema AND c.table_name = t.table_name
    WHERE @study_schema_ok = 1 AND FIND_IN_SET(r.n, @retire) > 0
    GROUP BY r.n, r.shape, r.parent_fk
)
SELECT REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@study_template,
       '{schema_hex}', HEX(DATABASE())), '{server_hex}', HEX(@@server_uuid)), '{table}', n),
       '{columns}', shape), '{parent}', parent_fk) AS cleanup_sql
FROM candidates
WHERE CAST(actual_shape AS BINARY) = CAST(shape AS BINARY)
ORDER BY n;
