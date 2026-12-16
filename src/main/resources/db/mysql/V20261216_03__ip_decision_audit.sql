-- Preserve the original enforcement timestamps and all existing incident records.
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'client_error_ip_attempt' AND column_name = 'comparison_at'), 'DO 0',
    'ALTER TABLE client_error_ip_attempt ADD COLUMN comparison_at TIMESTAMP(6) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'system_incident' AND column_name = 'block_decision'), 'DO 0',
    'ALTER TABLE system_incident ADD COLUMN block_decision VARCHAR(160) NULL');
PREPARE change_column FROM @ddl;
EXECUTE change_column;
DEALLOCATE PREPARE change_column;
