ALTER TABLE refresh_token
    ADD COLUMN session_id VARCHAR(36) NULL,
    ADD COLUMN client VARCHAR(16) NULL,
    ADD COLUMN last_seen_at DATETIME(6) NULL,
    ADD UNIQUE KEY uk_refresh_device_session (session_id);
