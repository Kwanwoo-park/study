CREATE TABLE IF NOT EXISTS client_error_ip_attempt (
    ip_address VARCHAR(45) NOT NULL,
    last_error_at DATETIME(6) NULL,
    PRIMARY KEY (ip_address),
    INDEX idx_client_error_ip_attempt_time (last_error_at)
) ENGINE=InnoDB;
