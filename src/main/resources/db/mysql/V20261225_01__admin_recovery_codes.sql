CREATE TABLE IF NOT EXISTS admin_recovery_code (
    code_hash VARCHAR(64) NOT NULL PRIMARY KEY,
    member_id BIGINT NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    INDEX ix_admin_recovery_member (member_id, used_at),
    CONSTRAINT fk_admin_recovery_member FOREIGN KEY (member_id)
        REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
