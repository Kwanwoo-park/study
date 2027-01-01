-- Disposable CI database only. Minimal legacy tables needed by the incremental migrations.
CREATE TABLE member (member_id BIGINT PRIMARY KEY);
INSERT INTO member VALUES (1);
CREATE TABLE diary (id BIGINT PRIMARY KEY, visibility VARCHAR(20) NOT NULL DEFAULT 'PUBLIC');
INSERT INTO diary (id, visibility) VALUES (1, 'PUBLIC'), (2, 'PRIVATE');
CREATE TABLE board (board_id BIGINT PRIMARY KEY, content VARCHAR(255) NOT NULL DEFAULT '', member_id BIGINT, register_time DATETIME(6));
CREATE TABLE board_img (id BIGINT PRIMARY KEY, board_id BIGINT, img_src VARCHAR(255));
CREATE TABLE message (id VARCHAR(255) PRIMARY KEY, room_id BIGINT, register_time DATETIME(6));
CREATE TABLE favorite (id BIGINT AUTO_INCREMENT PRIMARY KEY, `member` BIGINT, board BIGINT);
CREATE TABLE follow (id BIGINT PRIMARY KEY, follower BIGINT, `following` BIGINT);
CREATE TABLE kafka_outbox_event (id BIGINT PRIMARY KEY, topic VARCHAR(100), event_key VARCHAR(255), dead_lettered BIT);
CREATE TABLE room (id BIGINT PRIMARY KEY);
CREATE TABLE todo (id BIGINT PRIMARY KEY);
CREATE TABLE playground_avatar (member_id BIGINT PRIMARY KEY, character_name VARCHAR(48));
INSERT INTO playground_avatar VALUES (1, '하늘');

CREATE TABLE blocked_ip (ip_address VARCHAR(45) PRIMARY KEY, first_error_status INT);
CREATE TABLE login_ip_attempt (ip_address VARCHAR(45) PRIMARY KEY, failed_attempts INT NOT NULL) ENGINE=InnoDB;
INSERT INTO login_ip_attempt VALUES ('192.0.2.1', 3);
-- Retained by the empty-only migration. The review also has a known FK after V20261222_02.
CREATE TABLE book_review (
    book_review_id BIGINT PRIMARY KEY, author_member_id BIGINT, book_author VARCHAR(100),
    book_title VARCHAR(200), content TEXT, finished_date DATE, rating INT,
    register_time DATETIME(6), review_title VARCHAR(200), update_time DATETIME(6)
) ENGINE=InnoDB;
INSERT INTO book_review (book_review_id, author_member_id, content) VALUES (1, 1, 'archived');
-- An exact match with a dependent view must survive with its data.
CREATE TABLE ip (ip_id BIGINT PRIMARY KEY, member_id BIGINT, ip VARCHAR(45)) ENGINE=InnoDB;
INSERT INTO ip VALUES (1, 1, '192.0.2.2');
CREATE VIEW ip_reference AS SELECT ip_id FROM ip;
-- Deliberately missing last_error_at. An unexpected shape must survive even when empty.
CREATE TABLE client_error_ip_attempt (ip_address VARCHAR(45) PRIMARY KEY);
CREATE TABLE system_incident (id BIGINT PRIMARY KEY);
CREATE TABLE account_transaction (id BIGINT PRIMARY KEY);
CREATE TABLE notification (id BIGINT PRIMARY KEY);
CREATE TABLE chat_poll (id BIGINT PRIMARY KEY);
CREATE TABLE board_bookmark (id BIGINT PRIMARY KEY);
CREATE TABLE push_device (id VARCHAR(36) PRIMARY KEY);
CREATE TABLE chat_room_member (member_id BIGINT, room_id BIGINT, PRIMARY KEY (member_id, room_id));
CREATE TABLE bug_report (id BIGINT PRIMARY KEY);
CREATE TABLE report (
    id BIGINT PRIMARY KEY,
    target_type ENUM('MEMBER','BOARD','COMMENT','CHAT_MESSAGE') NOT NULL,
    action ENUM('NONE','CONTENT_DELETE','WARNING','TEMPORARY_SUSPEND','PERMANENT_BAN') NOT NULL
);
INSERT INTO report VALUES (1, 'MEMBER', 'WARNING'), (2, 'CHAT_MESSAGE', 'NONE');
CREATE TABLE admin_file (id VARCHAR(36) PRIMARY KEY, original_filename VARCHAR(255), created_at DATETIME(6));
CREATE TABLE admin_memo (id BIGINT PRIMARY KEY);
INSERT INTO account_transaction VALUES (1), (2);
