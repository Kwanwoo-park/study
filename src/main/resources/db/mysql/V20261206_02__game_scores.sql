CREATE TABLE IF NOT EXISTS game_score (
    id BIGINT NOT NULL AUTO_INCREMENT,
    member_id BIGINT NOT NULL,
    game VARCHAR(16) NOT NULL,
    score INT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_game_score_member_game UNIQUE (member_id, game),
    CONSTRAINT fk_game_score_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE,
    INDEX idx_game_score_ranking (game, score, id)
) ENGINE=InnoDB;
