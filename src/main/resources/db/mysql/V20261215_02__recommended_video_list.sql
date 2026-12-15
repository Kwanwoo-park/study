CREATE TABLE IF NOT EXISTS recommended_video (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    url VARCHAR(2048) NOT NULL,
    title VARCHAR(120) NULL,
    thumbnail VARCHAR(2048) NULL,
    view_count BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- The original manual migration constrained id to 1. Hibernate-created tables do not have that check.
SET @video_slot_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.table_constraints
            WHERE table_schema = DATABASE() AND table_name = 'recommended_video'
              AND constraint_name = 'ck_recommended_video_slot' AND constraint_type = 'CHECK'),
    'ALTER TABLE recommended_video DROP CHECK ck_recommended_video_slot', 'DO 0'
);
PREPARE video_slot_stmt FROM @video_slot_ddl;
EXECUTE video_slot_stmt;
DEALLOCATE PREPARE video_slot_stmt;

SET @video_columns = CONCAT_WS(', ',
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'recommended_video' AND column_name = 'id' AND extra LIKE '%auto_increment%'),
       NULL, 'MODIFY COLUMN id INT NOT NULL AUTO_INCREMENT'),
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'recommended_video' AND column_name = 'title'),
       NULL, 'ADD COLUMN title VARCHAR(120) NULL'),
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'recommended_video' AND column_name = 'thumbnail'),
       NULL, 'ADD COLUMN thumbnail VARCHAR(2048) NULL'),
    IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
               AND table_name = 'recommended_video' AND column_name = 'view_count'),
       NULL, 'ADD COLUMN view_count BIGINT NOT NULL DEFAULT 0')
);
SET @video_ddl = IF(@video_columns = '', 'DO 0', CONCAT('ALTER TABLE recommended_video ', @video_columns));
PREPARE video_stmt FROM @video_ddl;
EXECUTE video_stmt;
DEALLOCATE PREPARE video_stmt;
