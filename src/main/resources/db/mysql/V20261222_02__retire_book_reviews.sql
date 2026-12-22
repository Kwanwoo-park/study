-- Keep archived content. Account deletion used to remove the author's rows in Java.
-- Hibernate chose the constraint name and some installations never had this table.
SET @review_fk = (
    SELECT constraint_name
    FROM information_schema.key_column_usage
    WHERE table_schema = DATABASE() AND table_name = 'book_review' AND column_name = 'author_member_id'
      AND referenced_table_name = 'member' AND referenced_column_name = 'member_id'
);

SET @review_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'book_review' AND column_name = 'author_member_id'),
    CONCAT('ALTER TABLE book_review ',
           IF(@review_fk IS NULL, '', CONCAT('DROP FOREIGN KEY `', REPLACE(@review_fk, '`', '``'), '`, ')),
           'ADD FOREIGN KEY (author_member_id) REFERENCES `member` (member_id) ON DELETE CASCADE'),
    'SELECT 1'
);
PREPARE retire_reviews FROM @review_ddl;
EXECUTE retire_reviews;
DEALLOCATE PREPARE retire_reviews;
