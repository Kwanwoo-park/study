SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board' AND column_name='price'), 'DO 0', 'ALTER TABLE board ADD COLUMN price BIGINT NOT NULL DEFAULT 0');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board' AND column_name='preview'), 'DO 0', 'ALTER TABLE board ADD COLUMN preview VARCHAR(80)');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board' AND column_name='payout_account'), 'DO 0', 'ALTER TABLE board ADD COLUMN payout_account VARCHAR(32)');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board_img' AND column_name='photo_key'), 'DO 0', 'ALTER TABLE board_img ADD COLUMN photo_key VARBINARY(32)');
PREPARE payment_change FROM @ddl;
EXECUTE payment_change;
DEALLOCATE PREPARE payment_change;

CREATE TABLE IF NOT EXISTS board_purchase (
    transaction_id BIGINT PRIMARY KEY,
    buyer_id BIGINT NOT NULL,
    board_id BIGINT NOT NULL,
    CONSTRAINT uk_board_purchase UNIQUE (buyer_id, board_id),
    CONSTRAINT fk_purchase_transaction FOREIGN KEY (transaction_id) REFERENCES account_transaction(id),
    CONSTRAINT fk_purchase_buyer FOREIGN KEY (buyer_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_purchase_board FOREIGN KEY (board_id) REFERENCES board(board_id) ON DELETE CASCADE
) ENGINE=InnoDB;
