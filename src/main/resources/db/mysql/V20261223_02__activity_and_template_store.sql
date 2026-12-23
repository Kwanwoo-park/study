CREATE TABLE IF NOT EXISTS daily_challenge (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(36) NOT NULL UNIQUE,
    owner_id BIGINT NOT NULL,
    room_id BIGINT,
    link_open BIT NOT NULL DEFAULT 0,
    title VARCHAR(80) NOT NULL,
    goal VARCHAR(240) NOT NULL,
    starts DATE NOT NULL,
    ends DATE NOT NULL,
    closed BIT NOT NULL DEFAULT 0,
    INDEX idx_challenge_owner (owner_id, id),
    FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY (room_id) REFERENCES room(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS challenge_participant (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    challenge_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    joined DATE NOT NULL,
    active BIT NOT NULL,
    UNIQUE KEY uk_participant (challenge_id, member_id),
    INDEX idx_participant_member (member_id, active),
    FOREIGN KEY (challenge_id) REFERENCES daily_challenge(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS challenge_check (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    participant_id BIGINT NOT NULL,
    checked_on DATE NOT NULL,
    note VARCHAR(160) NOT NULL,
    board_id BIGINT,
    UNIQUE KEY uk_daily_check (participant_id, checked_on),
    FOREIGN KEY (participant_id) REFERENCES challenge_participant(id) ON DELETE CASCADE,
    FOREIGN KEY (board_id) REFERENCES board(board_id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS studio_profile (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL UNIQUE,
    intro VARCHAR(200) NOT NULL,
    goal VARCHAR(100) NOT NULL,
    show_activity BIT NOT NULL DEFAULT 0,
    board_id BIGINT,
    project_id BIGINT,
    template_key VARCHAR(36),
    challenge_key VARCHAR(36),
    revision BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY (board_id) REFERENCES board(board_id) ON DELETE SET NULL,
    FOREIGN KEY (project_id) REFERENCES work_project(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @store_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='plan_template' AND column_name='price'), 'DO 0',
    'ALTER TABLE plan_template ADD COLUMN price BIGINT NOT NULL DEFAULT 0, ADD COLUMN preview VARCHAR(120), ADD COLUMN payout_account VARCHAR(32), ADD INDEX idx_template_store(price,id)');
PREPARE store_migration FROM @store_sql;
EXECUTE store_migration;
DEALLOCATE PREPARE store_migration;

-- Purchases retain the edition bought even after the seller unlists or edits the original.
CREATE TABLE IF NOT EXISTS template_purchase (
    transaction_id BIGINT PRIMARY KEY,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT,
    edition VARCHAR(36) NOT NULL,
    title VARCHAR(120) NOT NULL,
    body LONGTEXT NOT NULL,
    price BIGINT NOT NULL,
    bought_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_template_buyer (buyer_id, edition),
    INDEX idx_template_sales (seller_id, transaction_id),
    FOREIGN KEY (transaction_id) REFERENCES account_transaction(id),
    FOREIGN KEY (buyer_id) REFERENCES member(member_id) ON DELETE CASCADE,
    FOREIGN KEY (seller_id) REFERENCES member(member_id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
