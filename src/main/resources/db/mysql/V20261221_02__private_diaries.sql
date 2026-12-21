-- Stop writers from the previous release before applying this change.
UPDATE diary
SET visibility = 'PRIVATE'
WHERE visibility IS NULL OR CAST(visibility AS BINARY) <> 'PRIVATE';

ALTER TABLE diary
    MODIFY COLUMN visibility VARCHAR(20) NOT NULL DEFAULT 'PRIVATE',
    ADD CONSTRAINT chk_diary_private CHECK (CAST(visibility AS BINARY) = 'PRIVATE');
