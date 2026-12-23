ALTER TABLE board MODIFY COLUMN content TEXT NOT NULL;

CREATE TABLE IF NOT EXISTS plan_template (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    body LONGTEXT NOT NULL,
    share_key VARCHAR(36) UNIQUE,
    revision BIGINT NOT NULL DEFAULT 0,
    INDEX idx_plan_owner (owner_id, id),
    FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS work_project (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    room_id BIGINT,
    title VARCHAR(120) NOT NULL,
    body LONGTEXT NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_project_request (owner_id, request_key),
    FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY (room_id) REFERENCES room(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS project_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    board_id BIGINT,
    memo_id BIGINT,
    todo_id BIGINT UNIQUE,
    room_task_id BIGINT UNIQUE,
    doing BIT NOT NULL DEFAULT 0,
    revision BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_project_board (project_id, board_id),
    UNIQUE KEY uk_project_memo (project_id, memo_id),
    CHECK ((board_id IS NOT NULL) + (memo_id IS NOT NULL) + (todo_id IS NOT NULL) + (room_task_id IS NOT NULL) = 1),
    FOREIGN KEY (project_id) REFERENCES work_project(id) ON DELETE CASCADE,
    FOREIGN KEY (author_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY (board_id) REFERENCES board(board_id) ON DELETE CASCADE,
    FOREIGN KEY (memo_id) REFERENCES admin_memo(id) ON DELETE CASCADE,
    FOREIGN KEY (todo_id) REFERENCES todo(id) ON DELETE CASCADE,
    FOREIGN KEY (room_task_id) REFERENCES room_task(id) ON DELETE CASCADE
) ENGINE=InnoDB;
