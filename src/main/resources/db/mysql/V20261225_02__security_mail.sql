CREATE TABLE IF NOT EXISTS security_mail (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    kind VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    due_at DATETIME(6) NULL,
    attempts INT NOT NULL DEFAULT 0,
    lease VARCHAR(36) NULL,
    INDEX ix_security_mail_due (due_at, id),
    CONSTRAINT fk_security_mail_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
