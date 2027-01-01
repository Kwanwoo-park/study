-- Disposable migration fixture. The member with ID 1 already exists.
CREATE TABLE book (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    author VARCHAR(255),
    bnum VARCHAR(255),
    borw SMALLINT,
    bsort VARCHAR(255),
    cond SMALLINT,
    publisher VARCHAR(255),
    ssort VARCHAR(255),
    title VARCHAR(255)
) ENGINE=InnoDB;
INSERT INTO book (author, bnum, borw, bsort, cond, publisher, ssort, title)
VALUES ('Test Author', 'TEST-1', 0, 'Test', 0, 'Test Press', 'Sample', 'Example Book');

CREATE TABLE game_score (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    game ENUM('PAIRS','SEQUENCE','SYMBOLS') NOT NULL,
    score INT NOT NULL,
    member_id BIGINT NOT NULL,
    UNIQUE KEY uk_game_score_member_game (member_id, game),
    KEY idx_game_score_ranking (game, score, id),
    CONSTRAINT fk_game_score_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
INSERT INTO game_score (game, score, member_id) VALUES ('SYMBOLS', 12, 1);

CREATE TABLE weekly_game_score (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    game ENUM('PAIRS','SEQUENCE','SYMBOLS') NOT NULL,
    score INT NOT NULL,
    week_start DATE NOT NULL,
    member_id BIGINT NOT NULL,
    UNIQUE KEY uk_weekly_game_member (week_start, game, member_id),
    KEY idx_weekly_game_ranking (week_start, game, score, id),
    CONSTRAINT fk_weekly_game_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
INSERT INTO weekly_game_score (game, score, week_start, member_id) VALUES ('SYMBOLS', 12, '2026-12-28', 1);

CREATE TABLE SPRING_SESSION (
    PRIMARY_ID CHAR(36) NOT NULL PRIMARY KEY,
    SESSION_ID CHAR(36) NOT NULL,
    CREATION_TIME BIGINT NOT NULL,
    LAST_ACCESS_TIME BIGINT NOT NULL,
    MAX_INACTIVE_INTERVAL INT NOT NULL,
    EXPIRY_TIME BIGINT NOT NULL,
    PRINCIPAL_NAME VARCHAR(100),
    UNIQUE KEY SPRING_SESSION_IX1 (SESSION_ID),
    KEY SPRING_SESSION_IX2 (EXPIRY_TIME),
    KEY SPRING_SESSION_IX3 (PRINCIPAL_NAME)
) ENGINE=InnoDB;
INSERT INTO SPRING_SESSION VALUES ('fixture-primary', 'fixture-session', 0, 0, 60, 60000, 'test-member');

CREATE TABLE SPRING_SESSION_ATTRIBUTES (
    SESSION_PRIMARY_ID CHAR(36) NOT NULL,
    ATTRIBUTE_NAME VARCHAR(200) NOT NULL,
    ATTRIBUTE_BYTES BLOB NOT NULL,
    PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT SPRING_SESSION_ATTRIBUTES_FK FOREIGN KEY (SESSION_PRIMARY_ID)
        REFERENCES SPRING_SESSION (PRIMARY_ID) ON DELETE CASCADE
) ENGINE=InnoDB;
INSERT INTO SPRING_SESSION_ATTRIBUTES VALUES ('fixture-primary', 'sample', X'01');
