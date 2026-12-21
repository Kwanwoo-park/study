-- Existing members have support disabled. Earlier PAYMENT entries are board purchases.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='member' AND column_name='support_account'), 'DO 0', 'ALTER TABLE member ADD COLUMN support_account VARCHAR(32)');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='account_transaction' AND column_name='payment_purpose'), 'DO 0', 'ALTER TABLE account_transaction ADD COLUMN payment_purpose VARCHAR(16)');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

CREATE TABLE IF NOT EXISTS support_payment (
    transaction_id BIGINT PRIMARY KEY,
    sender_id BIGINT NOT NULL,
    recipient_id BIGINT NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    message VARCHAR(80) NOT NULL,
    board_id BIGINT,
    CONSTRAINT uk_support_request UNIQUE (sender_id, request_key),
    INDEX idx_support_sent (sender_id, transaction_id),
    INDEX idx_support_received (recipient_id, transaction_id),
    CONSTRAINT fk_support_tx FOREIGN KEY (transaction_id) REFERENCES account_transaction(id),
    CONSTRAINT fk_support_sender FOREIGN KEY (sender_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_support_recipient FOREIGN KEY (recipient_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS split_bill (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    meeting_id BIGINT,
    request_key VARCHAR(36) NOT NULL,
    payout_account VARCHAR(32) NOT NULL,
    title VARCHAR(60) NOT NULL,
    total BIGINT NOT NULL,
    headcount INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    reminded_at DATETIME(6),
    closed_at DATETIME(6),
    CONSTRAINT uk_split_request UNIQUE (owner_id, request_key),
    INDEX idx_split_room (room_id, id),
    CONSTRAINT fk_split_owner FOREIGN KEY (owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_split_room FOREIGN KEY (room_id) REFERENCES room(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS split_share (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    bill_id BIGINT NOT NULL,
    member_id BIGINT,
    transaction_id BIGINT,
    CONSTRAINT uk_split_member UNIQUE (bill_id, member_id),
    CONSTRAINT uk_share_payment UNIQUE (transaction_id),
    INDEX idx_share_member (member_id, bill_id),
    CONSTRAINT fk_share_bill FOREIGN KEY (bill_id) REFERENCES split_bill(id) ON DELETE CASCADE,
    CONSTRAINT fk_share_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE SET NULL,
    CONSTRAINT fk_share_tx FOREIGN KEY (transaction_id) REFERENCES account_transaction(id)
) ENGINE=InnoDB;
