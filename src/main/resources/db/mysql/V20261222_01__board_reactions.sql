-- Stop old writers first. A legacy heart is the default. An explicit emoji takes precedence.
ALTER TABLE favorite
    ADD COLUMN emoji VARCHAR(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '❤️';

UPDATE favorite f
JOIN member_mark m ON m.owner_id = f.`member` AND m.target_key = CAST(f.board AS CHAR)
SET f.emoji = m.label
WHERE m.kind = 'BOARD_EMOJI' AND m.label COLLATE utf8mb4_bin IN ('❤️','👍','😂','😮','😢','👏');

INSERT INTO favorite (`member`, board, emoji)
SELECT m.owner_id, b.board_id, m.label
FROM member_mark m
JOIN board b ON m.target_key = CAST(b.board_id AS CHAR)
JOIN member u ON u.member_id = m.owner_id
LEFT JOIN favorite f ON f.`member` = m.owner_id AND f.board = b.board_id
WHERE m.kind = 'BOARD_EMOJI' AND m.label COLLATE utf8mb4_bin IN ('❤️','👍','😂','😮','😢','👏')
  AND f.id IS NULL;
-- Keep the original marks for recovery. The new application only reads favorite for posts.
