CREATE TABLE IF NOT EXISTS bug_report (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    screen VARCHAR(100) NULL,
    description VARCHAR(2000) NOT NULL,
    register_time DATETIME(6) NOT NULL,
    update_time DATETIME(6) NOT NULL,
    CONSTRAINT fk_bug_report_member FOREIGN KEY (reporter_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
