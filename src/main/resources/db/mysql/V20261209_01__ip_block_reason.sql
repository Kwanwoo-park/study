ALTER TABLE blocked_ip
    ADD COLUMN rule VARCHAR(32) NULL,
    ADD COLUMN request_path VARCHAR(500) NULL,
    ADD COLUMN http_status INT NULL;
