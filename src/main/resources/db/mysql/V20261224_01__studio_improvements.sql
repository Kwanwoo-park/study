SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='plan_template' AND column_name='version_key'), 'DO 0',
    'ALTER TABLE plan_template ADD version_key VARCHAR(36), ADD paused BIT NOT NULL DEFAULT 0, ADD starred BIT NOT NULL DEFAULT 0, ADD tags VARCHAR(120), ADD copies BIGINT NOT NULL DEFAULT 0');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='template_purchase' AND column_name='version_key'), 'DO 0',
    'ALTER TABLE template_purchase ADD version_key VARCHAR(36), ADD source_id BIGINT, ADD rating INT, ADD review VARCHAR(400), ADD refund_account VARCHAR(32), ADD refund_reason VARCHAR(200), ADD refund_id BIGINT, ADD UNIQUE KEY uk_buyer_version (buyer_id,version_key), ADD INDEX idx_order_source (source_id,buyer_id)');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='work_project' AND column_name='archived'), 'DO 0',
    'ALTER TABLE work_project ADD archived BIT NOT NULL DEFAULT 0');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='project_item' AND column_name='priority_order'), 'DO 0',
    'ALTER TABLE project_item ADD priority_order BIGINT NOT NULL DEFAULT 0, ADD description TEXT');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='daily_challenge' AND column_name='weekdays'), 'DO 0',
    'ALTER TABLE daily_challenge ADD weekdays VARCHAR(7) DEFAULT NULL');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='challenge_participant' AND column_name='remind_time'), 'DO 0',
    'ALTER TABLE challenge_participant ADD remind_time VARCHAR(5), ADD reminded_on DATE, ADD INDEX idx_challenge_reminders (active,remind_time,reminded_on)');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='studio_profile' AND column_name='include_private'), 'DO 0',
    'ALTER TABLE studio_profile ADD include_private BIT NOT NULL DEFAULT 0, ADD include_room BIT NOT NULL DEFAULT 0, ADD section_order VARCHAR(100), ADD extra_pins VARCHAR(1100)');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

-- The original edition link remains a permanent receipt for its buyer.
UPDATE plan_template SET version_key=share_key WHERE price>0 AND version_key IS NULL;
UPDATE template_purchase p LEFT JOIN plan_template t ON t.share_key=p.edition
    SET p.version_key=p.edition,p.source_id=t.id WHERE p.version_key IS NULL;

CREATE TABLE IF NOT EXISTS template_revision (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    body LONGTEXT NOT NULL,
    saved_at DATETIME(6) NOT NULL,
    INDEX idx_template_history(template_id,id),
    FOREIGN KEY (template_id) REFERENCES plan_template(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS project_draft (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    body LONGTEXT NOT NULL,
    base_revision BIGINT NOT NULL,
    edit_key VARCHAR(36) NOT NULL,
    modified_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_project_draft(project_id,member_id,edit_key),
    FOREIGN KEY (project_id) REFERENCES work_project(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS project_change (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    actor VARCHAR(120) NOT NULL,
    event_text VARCHAR(500) NOT NULL,
    changed_at DATETIME(6) NOT NULL,
    INDEX idx_project_log(project_id,id),
    FOREIGN KEY (project_id) REFERENCES work_project(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE report MODIFY COLUMN target_type ENUM('MEMBER','BOARD','COMMENT','CHAT_MESSAGE','FORBIDDEN_WORD','TEMPLATE') NOT NULL;

-- Previous challenges were daily. Backfill consecutive runs once before selective weekdays are enabled.
SET @studio_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='challenge_check' AND column_name='run_length'), 'DO 0',
    'ALTER TABLE challenge_check ADD run_length INT NOT NULL DEFAULT 0');
PREPARE studio_change FROM @studio_sql;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

UPDATE challenge_check x JOIN (
    SELECT id, ROW_NUMBER() OVER (PARTITION BY participant_id, series ORDER BY checked_on) AS run_length
    FROM (
        SELECT id,participant_id,checked_on,
            TO_DAYS(checked_on) - ROW_NUMBER() OVER (PARTITION BY participant_id ORDER BY checked_on) AS series
        FROM challenge_check
    ) days
) computed ON computed.id=x.id
SET x.run_length=computed.run_length WHERE x.run_length=0;
