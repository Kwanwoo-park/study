-- Disposable CI database only. Minimal legacy tables needed by the incremental migrations.
CREATE TABLE member (member_id BIGINT PRIMARY KEY);
CREATE TABLE board (id BIGINT PRIMARY KEY);
CREATE TABLE room (id BIGINT PRIMARY KEY);
CREATE TABLE todo (id BIGINT PRIMARY KEY);
CREATE TABLE playground_avatar (member_id BIGINT PRIMARY KEY, character_name VARCHAR(48));
INSERT INTO playground_avatar VALUES (1, '하늘');

CREATE TABLE blocked_ip (ip_address VARCHAR(45) PRIMARY KEY, first_error_status INT);
CREATE TABLE client_error_ip_attempt (ip_address VARCHAR(45) PRIMARY KEY);
CREATE TABLE system_incident (id BIGINT PRIMARY KEY);
CREATE TABLE account_transaction (id BIGINT PRIMARY KEY);
CREATE TABLE chat_room_member (member_id BIGINT, room_id BIGINT, PRIMARY KEY (member_id, room_id));
CREATE TABLE bug_report (id BIGINT PRIMARY KEY);
CREATE TABLE admin_memo (id BIGINT PRIMARY KEY);
INSERT INTO account_transaction VALUES (1), (2);
