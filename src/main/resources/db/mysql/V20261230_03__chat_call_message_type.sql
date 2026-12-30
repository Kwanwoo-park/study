-- Hibernate versions that generated an ordinal CHECK for MessageType only
-- allowed ENTER..QUIT (0..3). Leave schemas without that exact check alone.
SET @old_message_type_check = (
    SELECT tc.CONSTRAINT_NAME
    FROM information_schema.TABLE_CONSTRAINTS tc
    JOIN information_schema.CHECK_CONSTRAINTS cc
      ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME
    WHERE tc.CONSTRAINT_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'message'
      AND tc.CONSTRAINT_TYPE = 'CHECK'
      AND REGEXP_REPLACE(LOWER(cc.CHECK_CLAUSE), '[`()[:space:]]', '') IN
          ('typebetween0and3', 'type>=0andtype<=3', 'typein0,1,2,3')
    LIMIT 1
);
SET @ddl = IF(@old_message_type_check IS NULL, 'DO 0',
    CONCAT('ALTER TABLE `message` DROP CHECK `', REPLACE(@old_message_type_check, '`', '``'),
           '`, ADD CONSTRAINT chk_message_type_call CHECK (`type` BETWEEN 0 AND 4)'));
PREPARE message_type_change FROM @ddl;
EXECUTE message_type_change;
DEALLOCATE PREPARE message_type_change;
