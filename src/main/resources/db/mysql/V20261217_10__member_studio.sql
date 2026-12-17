CREATE TABLE IF NOT EXISTS member_mark (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, kind VARCHAR(30) NOT NULL,
    target_key VARCHAR(160) NOT NULL, label VARCHAR(500), changed_at DATETIME(6),
    FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
    UNIQUE KEY uk_mark(owner_id, kind, target_key), INDEX idx_mark_target(kind,target_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='recommended_video' AND column_name='category'),'DO 0','ALTER TABLE recommended_video ADD COLUMN category VARCHAR(30)');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;
CREATE TABLE IF NOT EXISTS video_watch (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, video_id INT NOT NULL,
 elapsed INT NOT NULL, duration INT NOT NULL, watched BIGINT NOT NULL, finished BOOLEAN NOT NULL, last_seen DATETIME(6),
 UNIQUE KEY uk_watch(owner_id,video_id), FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
 FOREIGN KEY(video_id) REFERENCES recommended_video(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS video_comment (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, video_id INT NOT NULL,
 body VARCHAR(500), at_second INT NOT NULL, created_at DATETIME(6),
 FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE,
 FOREIGN KEY(video_id) REFERENCES recommended_video(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS video_playlist (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, title VARCHAR(60),
 FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS playlist_track (
 playlist_id BIGINT NOT NULL, track_index INT NOT NULL, video_id INT NOT NULL,
 PRIMARY KEY(playlist_id,track_index), FOREIGN KEY(playlist_id) REFERENCES video_playlist(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board' AND column_name='publication'),'DO 0','ALTER TABLE board ADD COLUMN publication VARCHAR(12) NOT NULL DEFAULT ''LIVE''');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='board' AND column_name='release_at'),'DO 0','ALTER TABLE board ADD COLUMN release_at DATETIME(6)');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room' AND column_name='host_id'),'DO 0','ALTER TABLE room ADD COLUMN host_id BIGINT');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='room' AND column_name='announcement'),'DO 0','ALTER TABLE room ADD COLUMN announcement VARCHAR(500)');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;
CREATE TABLE IF NOT EXISTS room_task (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, room_id BIGINT NOT NULL, owner_member_id BIGINT NOT NULL, assignee_member_id BIGINT NOT NULL,
 due DATE, body VARCHAR(255), done BOOLEAN NOT NULL,
 FOREIGN KEY(room_id) REFERENCES room(id) ON DELETE CASCADE,
 FOREIGN KEY(owner_member_id) REFERENCES member(member_id) ON DELETE CASCADE,
 FOREIGN KEY(assignee_member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS focus_session (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, minutes INT NOT NULL, ends_at DATETIME(6) NOT NULL,
 INDEX idx_focus_end(owner_id,ends_at), FOREIGN KEY(owner_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS memo_grant (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, memo_id BIGINT NOT NULL, recipient_id BIGINT NOT NULL, editable BOOLEAN NOT NULL,
 UNIQUE(memo_id,recipient_id), FOREIGN KEY(memo_id) REFERENCES admin_memo(id) ON DELETE CASCADE,
 FOREIGN KEY(recipient_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS roof_locker (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, member_id BIGINT NOT NULL UNIQUE, coins INT NOT NULL, owned INT NOT NULL,
 fish INT NOT NULL, catches INT NOT NULL, bite BIGINT NOT NULL, quest_day DATE, claimed INT NOT NULL,
 badge VARCHAR(255), title VARCHAR(255), tiles VARCHAR(255), last_raid VARCHAR(255), raid_day DATE, raids INT NOT NULL,
 FOREIGN KEY(member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS studio_ops (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, kind VARCHAR(16), label VARCHAR(240), logged_at DATETIME(6),
 amount BIGINT NOT NULL, errors BIGINT NOT NULL, latency BIGINT NOT NULL, actor BIGINT,
 INDEX idx_ops_kind(kind,logged_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS studio_active_day (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, visited DATE NOT NULL, member_id BIGINT NOT NULL, UNIQUE(visited,member_id),
 FOREIGN KEY(member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='board' AND index_name='idx_board_due'),'DO 0','CREATE INDEX idx_board_due ON board(publication,release_at,board_id)');
PREPARE studio_change FROM @ddl;
EXECUTE studio_change;
DEALLOCATE PREPARE studio_change;
