-- Preserve the entitlement when a saved edition is restored.
SET @edition_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='template_revision' AND column_name='version_key'), 'DO 0',
    'ALTER TABLE template_revision ADD COLUMN version_key VARCHAR(36)');
PREPARE edition_change FROM @edition_sql;
EXECUTE edition_change;
DEALLOCATE PREPARE edition_change;

CREATE TABLE IF NOT EXISTS template_refund_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    action_name VARCHAR(12) NOT NULL,
    reason VARCHAR(200),
    happened_at DATETIME(6) NOT NULL,
    INDEX idx_refund_events (order_id,id),
    FOREIGN KEY (order_id) REFERENCES template_purchase(transaction_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
