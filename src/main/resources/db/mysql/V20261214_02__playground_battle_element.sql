SET @avatar_element_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
            AND table_name = 'playground_avatar' AND column_name = 'battle_element'),
    'DO 0', 'ALTER TABLE playground_avatar ADD COLUMN battle_element VARCHAR(16) NULL'
);
PREPARE avatar_element_stmt FROM @avatar_element_ddl;
EXECUTE avatar_element_stmt;
DEALLOCATE PREPARE avatar_element_stmt;
