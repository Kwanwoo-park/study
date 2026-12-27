SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='kafka_dead_letter')
 AND NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='kafka_dead_letter' AND column_name='channel'),
 'ALTER TABLE kafka_dead_letter ADD COLUMN channel VARCHAR(12) NOT NULL DEFAULT ''ALL'', DROP INDEX uk_kafka_dlt_source, ADD UNIQUE INDEX uk_kafka_dlt_source(source_topic,source_partition,source_offset,channel)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='integration_event_log' AND column_name='route' AND data_type='enum'),
    'ALTER TABLE integration_event_log MODIFY COLUMN route VARCHAR(40) NOT NULL', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS activity_event (
 event_id VARCHAR(36) PRIMARY KEY, kind VARCHAR(24) NOT NULL, occurred_at BIGINT NOT NULL,
 actor BIGINT NOT NULL, subject VARCHAR(100) NOT NULL, related BIGINT, source_offset BIGINT NOT NULL,
 INDEX idx_activity_time (occurred_at,kind), INDEX idx_activity_kind (kind,occurred_at),
 INDEX idx_activity_actor (actor,occurred_at), INDEX idx_activity_subject (subject,kind,occurred_at)
);
CREATE TABLE IF NOT EXISTS activity_search_term (
 board_id BIGINT NOT NULL, term VARCHAR(60) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 PRIMARY KEY (board_id,term), INDEX idx_activity_term (term,board_id),
 FOREIGN KEY (board_id) REFERENCES board(board_id) ON DELETE CASCADE
);
