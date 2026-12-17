SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'chat_poll' AND column_name = 'meeting_notes'), 'DO 0', 'ALTER TABLE chat_poll ADD COLUMN meeting_notes TEXT');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'chat_poll' AND column_name = 'meeting_revision'), 'DO 0', 'ALTER TABLE chat_poll ADD COLUMN meeting_revision BIGINT NOT NULL DEFAULT 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'chat_poll' AND column_name = 'meeting_reminded_at'), 'DO 0', 'ALTER TABLE chat_poll ADD COLUMN meeting_reminded_at DATETIME(6)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='chat_poll' AND index_name='idx_meeting_reminders'), 'DO 0', 'CREATE INDEX idx_meeting_reminders ON chat_poll(meeting_reminded_at,meeting_at)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS meeting_attendance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, poll_id BIGINT NOT NULL, member_id BIGINT NOT NULL, answer VARCHAR(8) NOT NULL,
    UNIQUE (poll_id, member_id), FOREIGN KEY (poll_id) REFERENCES chat_poll(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS resource_point (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, sampled_at BIGINT NOT NULL, deployment VARCHAR(96) NOT NULL,
    samples INT NOT NULL, hourly BIT NOT NULL, cpu DOUBLE, used_bytes BIGINT, swap_bytes BIGINT, rss_bytes BIGINT,
    heap_bytes BIGINT, non_heap_bytes BIGINT, redis_bytes BIGINT, kafka_bytes BIGINT, sockets BIGINT,
    gc_count BIGINT NOT NULL, gc_millis BIGINT NOT NULL, INDEX idx_resource_sample(sampled_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'kafka_outbox_event' AND column_name = 'trace_id'), 'DO 0', 'ALTER TABLE kafka_outbox_event ADD COLUMN trace_id VARCHAR(36)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS trace_step (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, trace_id VARCHAR(36) NOT NULL, started_at BIGINT NOT NULL,
    stage VARCHAR(32) NOT NULL, result VARCHAR(24) NOT NULL, elapsed_ms BIGINT NOT NULL,
    INDEX idx_trace_recent(started_at), INDEX idx_trace_id(trace_id, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
