-- Existing installations may already have some columns from a Hibernate update.

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'blocked_ip' AND column_name = 'first_error_at'), 'DO 0',
    'ALTER TABLE blocked_ip ADD COLUMN first_error_at DATETIME(6) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'blocked_ip' AND column_name = 'first_error_path'), 'DO 0',
    'ALTER TABLE blocked_ip ADD COLUMN first_error_path VARCHAR(500) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'blocked_ip' AND column_name = 'first_error_status'), 'DO 0',
    'ALTER TABLE blocked_ip ADD COLUMN first_error_status INT NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'client_error_ip_attempt' AND column_name = 'last_error_path'), 'DO 0',
    'ALTER TABLE client_error_ip_attempt ADD COLUMN last_error_path VARCHAR(500) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'client_error_ip_attempt' AND column_name = 'last_error_status'), 'DO 0',
    'ALTER TABLE client_error_ip_attempt ADD COLUMN last_error_status INT NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'account_transaction' AND column_name = 'operation_key'), 'DO 0',
    'ALTER TABLE account_transaction ADD COLUMN operation_key VARCHAR(60) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'chat_room_member' AND column_name = 'last_read_id'), 'DO 0',
    'ALTER TABLE chat_room_member ADD COLUMN last_read_id VARCHAR(255) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
    AND table_name = 'account_transaction' AND non_unique = 0 GROUP BY index_name
    HAVING COUNT(*) = 1 AND MAX(column_name) = 'operation_key'), 'DO 0',
    'CREATE UNIQUE INDEX uk_transaction_operation ON account_transaction(operation_key)');
PREPARE change_index FROM @ddl;
EXECUTE change_index;
DEALLOCATE PREPARE change_index;

CREATE TABLE IF NOT EXISTS image_deletion (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    location VARCHAR(2048) NOT NULL,
    due_at TIMESTAMP(6) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    INDEX idx_image_deletion_due (due_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bug_progress (
    report_id BIGINT NOT NULL,
    step_no INT NOT NULL,
    state VARCHAR(20) NOT NULL,
    operator_id BIGINT,
    changed_at DATETIME(6),
    build_id VARCHAR(64),
    incident_id BIGINT,
    note VARCHAR(500),
    PRIMARY KEY (report_id, step_no),
    CONSTRAINT fk_progress_report FOREIGN KEY (report_id) REFERENCES bug_report(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS memo_revision (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    memo_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    content LONGTEXT NOT NULL,
    saved_at DATETIME(6),
    INDEX idx_memo_revision (memo_id, id),
    CONSTRAINT fk_revision_memo FOREIGN KEY (memo_id) REFERENCES admin_memo(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS saved_video (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    video_id INT NOT NULL,
    UNIQUE KEY uk_saved_video (member_id, video_id),
    CONSTRAINT fk_saved_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_saved_video FOREIGN KEY (video_id) REFERENCES recommended_video(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS roof_record (
    event_key VARCHAR(80) PRIMARY KEY,
    member_id BIGINT NOT NULL,
    played DATETIME(6) NOT NULL,
    result VARCHAR(12) NOT NULL,
    xp INT NOT NULL,
    turns INT NOT NULL,
    practice BOOLEAN NOT NULL,
    opponent_id BIGINT,
    opponent VARCHAR(80),
    element VARCHAR(16),
    opponent_element VARCHAR(16),
    INDEX idx_roof_history (member_id, played),
    INDEX idx_roof_week (played, result),
    CONSTRAINT fk_roof_record_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS roof_preset (
    member_id BIGINT NOT NULL,
    slot_no INT NOT NULL,
    skin_tone INT NOT NULL,
    hair_style INT NOT NULL,
    hair_color INT NOT NULL,
    top_style INT NOT NULL,
    bottom_style INT NOT NULL,
    shoe_color INT NOT NULL,
    accessory INT NOT NULL,
    accessory_mask INT,
    skin_rgb INT,
    hair_rgb INT,
    top_rgb INT,
    bottom_rgb INT,
    shoes_rgb INT,
    PRIMARY KEY (member_id, slot_no),
    CONSTRAINT fk_preset_avatar FOREIGN KEY (member_id) REFERENCES playground_avatar(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
