CREATE TABLE IF NOT EXISTS weekly_game_score (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    week_start DATE NOT NULL,
    game VARCHAR(16) NOT NULL,
    score INT NOT NULL,
    CONSTRAINT fk_weekly_game_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    UNIQUE KEY uk_weekly_game_member (week_start, game, member_id),
    KEY idx_weekly_game_ranking (week_start, game, score, id)
) ENGINE=InnoDB;
