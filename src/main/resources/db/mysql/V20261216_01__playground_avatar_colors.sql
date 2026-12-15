-- NULL keeps the original style color, including for avatars created before the color editor.
SELECT GROUP_CONCAT(CONCAT('ADD COLUMN ', wanted.name, ' INT NULL') ORDER BY wanted.name)
INTO @avatar_color_columns
FROM (
    SELECT 'skin_rgb' AS name UNION ALL
    SELECT 'hair_rgb' UNION ALL
    SELECT 'top_rgb' UNION ALL
    SELECT 'bottom_rgb' UNION ALL
    SELECT 'shoes_rgb'
) AS wanted
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'playground_avatar' AND column_name = wanted.name
);

SET @avatar_color_ddl = IFNULL(CONCAT('ALTER TABLE playground_avatar ', @avatar_color_columns), 'DO 0');
PREPARE avatar_color_stmt FROM @avatar_color_ddl;
EXECUTE avatar_color_stmt;
DEALLOCATE PREPARE avatar_color_stmt;
