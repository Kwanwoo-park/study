-- Existing direct conversations keep their history. Only verified pairs receive a key on next access.

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room' AND column_name='direct_pair'),'DO 0','ALTER TABLE room ADD COLUMN direct_pair VARCHAR(42)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room' AND column_name='deputy_id'),'DO 0','ALTER TABLE room ADD COLUMN deputy_id BIGINT');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='in_progress'),'DO 0','ALTER TABLE room_task ADD COLUMN in_progress BOOLEAN NOT NULL DEFAULT FALSE');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='completed_at'),'DO 0','ALTER TABLE room_task ADD COLUMN completed_at DATETIME(6)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='reminded_at'),'DO 0','ALTER TABLE room_task ADD COLUMN reminded_at DATETIME(6)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='meeting_id'),'DO 0','ALTER TABLE room_task ADD COLUMN meeting_id BIGINT');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='request_key'),'DO 0','ALTER TABLE room_task ADD COLUMN request_key VARCHAR(36)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room_task' AND column_name='revision'),'DO 0','ALTER TABLE room_task ADD COLUMN revision BIGINT NOT NULL DEFAULT 0');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='chat_poll' AND column_name='series_root'),'DO 0','ALTER TABLE chat_poll ADD COLUMN series_root BIGINT');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='chat_poll' AND column_name='repeat_weeks'),'DO 0','ALTER TABLE chat_poll ADD COLUMN repeat_weeks INT NOT NULL DEFAULT 0');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='focus_session' AND column_name='rooftop'),'DO 0','ALTER TABLE focus_session ADD COLUMN rooftop BOOLEAN NOT NULL DEFAULT FALSE');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='focus_session' AND column_name='source_kind'),'DO 0','ALTER TABLE focus_session ADD COLUMN source_kind VARCHAR(16)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='focus_session' AND column_name='source_id'),'DO 0','ALTER TABLE focus_session ADD COLUMN source_id BIGINT');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='bug_report' AND column_name='trace_id'),'DO 0','ALTER TABLE bug_report ADD COLUMN trace_id VARCHAR(36)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='system_incident' AND column_name='first_at'),'DO 0','ALTER TABLE system_incident ADD COLUMN first_at DATETIME(6)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='studio_ops' AND column_name='peak_heap'),'DO 0','ALTER TABLE studio_ops ADD COLUMN peak_heap BIGINT');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='room' AND index_name='uk_room_pair'),'DO 0','CREATE UNIQUE INDEX uk_room_pair ON room(direct_pair)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='room_task' AND index_name='uk_room_task_request'),'DO 0','CREATE UNIQUE INDEX uk_room_task_request ON room_task(room_id,request_key)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='room_task' AND index_name='idx_room_task_due'),'DO 0','CREATE INDEX idx_room_task_due ON room_task(done,due,reminded_at)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='focus_session' AND index_name='idx_focus_group'),'DO 0','CREATE INDEX idx_focus_group ON focus_session(rooftop,ends_at)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='chat_poll' AND column_name='response_due_at'),'DO 0','ALTER TABLE chat_poll ADD COLUMN response_due_at DATETIME(6)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='chat_poll' AND index_name='idx_poll_response'),'DO 0','CREATE INDEX idx_poll_response ON chat_poll(response_due_at)');
PREPARE collaboration FROM @ddl;
EXECUTE collaboration;
DEALLOCATE PREPARE collaboration;

CREATE TABLE IF NOT EXISTS shared_edit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, memo_id BIGINT NOT NULL,
    editor VARCHAR(255), title VARCHAR(255), content LONGTEXT, after_title VARCHAR(255), after_content LONGTEXT,
    saved_at DATETIME(6), INDEX idx_shared_history(memo_id,id),
    FOREIGN KEY(memo_id) REFERENCES admin_memo(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS garden_entry (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, visitor_id BIGINT NOT NULL,
    body VARCHAR(160), visited_at DATETIME(6), INDEX idx_garden_owner(owner_id,id),
    FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY(visitor_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS roof_tile (
    slot INT PRIMARY KEY, owner_id BIGINT NOT NULL, decoration INT NOT NULL, revision BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
