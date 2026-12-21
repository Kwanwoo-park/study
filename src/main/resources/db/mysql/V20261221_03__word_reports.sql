-- Keep past reports and the existing moderation dictionary intact.
ALTER TABLE report
    MODIFY COLUMN target_type ENUM('MEMBER','BOARD','COMMENT','CHAT_MESSAGE','FORBIDDEN_WORD') NOT NULL,
    MODIFY COLUMN action ENUM('NONE','CONTENT_DELETE','WARNING','TEMPORARY_SUSPEND','PERMANENT_BAN','REGISTER_WORD') NOT NULL,
    ADD COLUMN pending_word VARCHAR(100) NULL,
    ADD CONSTRAINT uk_report_pending_word UNIQUE (pending_word);
