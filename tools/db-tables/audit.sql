-- MySQL 8+. Run in a new session with the study schema selected.
-- Read-only inventory. Estimates are informational, never a test for emptiness.
SET @study_entities = '[
  "account", "account_interest", "account_transaction", "activity_event", "activity_search_term",
  "admin_authenticator", "admin_file", "admin_memo", "admin_recovery_code", "blocked_ip",
  "board", "board_bookmark", "board_img", "board_purchase", "bug_report",
  "challenge_check", "challenge_participant", "chat_image_upload", "chat_message_hidden",
  "chat_message_img", "chat_poll", "chat_poll_vote", "chat_room_member", "collection", "comment",
  "daily_challenge", "diary", "diary_image", "email_verification_attempt", "favorite", "focus_session",
  "follow", "forbidden", "garden_entry", "image_deletion", "integration_event_log",
  "kafka_dead_letter", "kafka_outbox_event", "meeting_attendance", "member", "member_appeal",
  "member_mark", "member_sanction", "memo_draft_cleanup", "memo_grant", "memo_revision",
  "message", "notification", "plan_template", "playground_avatar", "playground_message",
  "project_change", "project_draft", "project_item", "push_device", "recommended_video",
  "refresh_token", "reply", "report", "resource_point", "roof_locker",
  "roof_record", "roof_tile", "room", "room_task", "saved_video", "savings_auto_transfer",
  "scheduled_chat", "security_mail", "shared_edit", "split_bill", "split_share", "studio_active_day",
  "studio_ops", "studio_profile", "support_payment", "system_incident", "template_purchase",
  "template_refund_event", "template_revision", "todo", "todo_series", "trace_step", "trashed_memo",
  "video_comment", "video_playlist", "video_watch", "work_project"
]';
SET @study_collections = '["bug_progress", "chat_poll_option", "playlist_track", "roof_preset"]';
SET @study_jdbc = '["chat_attachment", "chat_call_identity", "chat_call_log", "chat_change",
                     "chat_change_cursor", "chat_client_issue", "chat_cloud_draft", "chat_device"]';
SET @study_history = '["flyway_schema_history", "study_schema_migration"]';
SET @study_retired = '["book", "book_borrow", "book_review", "client_error_ip_attempt", "diary_todo",
                       "game_score", "image_cleanup_task", "ip", "login_ip_attempt", "weekly_game_score",
                       "SPRING_SESSION", "SPRING_SESSION_ATTRIBUTES"]';

WITH catalog AS (
    SELECT n, 'JPA' AS kind FROM JSON_TABLE(@study_entities, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) x
    UNION ALL
    SELECT n, 'COLLECTION' FROM JSON_TABLE(@study_collections, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) x
    UNION ALL
    SELECT n, 'JDBC' FROM JSON_TABLE(@study_jdbc, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) x
    UNION ALL
    SELECT n, 'HISTORY' FROM JSON_TABLE(@study_history, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) x
    UNION ALL
    SELECT n, 'RETIRED' FROM JSON_TABLE(@study_retired, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) x
), actual AS (
    SELECT table_name, table_type, table_rows, data_length, index_length
    FROM information_schema.tables WHERE table_schema = DATABASE()
), inventory AS (
    SELECT t.table_name AS n,
           CASE WHEN t.table_type <> 'BASE TABLE' THEN 'VIEW'
                ELSE COALESCE(c.kind, 'REVIEW') END AS usage_class,
           t.table_rows AS estimated_rows, ROUND((t.data_length + t.index_length) / 1048576, 2) AS size_mib
    FROM actual t LEFT JOIN catalog c ON CAST(t.table_name AS BINARY) = CAST(c.n AS BINARY)
    UNION ALL
    SELECT c.n, CONCAT('MISSING_', c.kind), NULL, NULL
    FROM catalog c
    WHERE c.kind IN ('JPA', 'COLLECTION', 'JDBC') AND NOT EXISTS (
        SELECT 1 FROM actual t WHERE t.table_type = 'BASE TABLE' AND CAST(t.table_name AS BINARY) = CAST(c.n AS BINARY)
    )
)
SELECT DATABASE() AS schema_name, i.n AS table_name, i.usage_class, i.estimated_rows, i.size_mib,
       (SELECT COUNT(*) FROM information_schema.referential_constraints f
        WHERE f.unique_constraint_schema = DATABASE() AND f.referenced_table_name = i.n) AS incoming_fks,
       (SELECT COUNT(*) FROM information_schema.referential_constraints f
        WHERE f.constraint_schema = DATABASE() AND f.table_name = i.n) AS outgoing_fks,
       (SELECT COUNT(*) FROM information_schema.view_table_usage v
        WHERE v.table_schema = DATABASE() AND v.table_name = i.n) AS dependent_views,
       (SELECT COUNT(*) FROM information_schema.triggers t
        WHERE t.event_object_schema = DATABASE() AND t.event_object_table = i.n) AS table_triggers
FROM inventory i ORDER BY i.usage_class, i.n;

-- Probe only existing, explicitly retired base tables. Names come from the fixed list above.
SET @study_old_limit = @@session.group_concat_max_len;
SET SESSION group_concat_max_len = 16384;
SELECT COALESCE(GROUP_CONCAT(
    CONCAT('SELECT ''', c.n, ''' AS retired_table, EXISTS (SELECT 1 FROM `', c.n, '`) AS has_rows')
    ORDER BY c.n SEPARATOR ' UNION ALL '),
    'SELECT NULL AS retired_table, NULL AS has_rows WHERE FALSE')
INTO @study_probe
FROM JSON_TABLE(@study_retired, '$[*]' COLUMNS(n VARCHAR(64) PATH '$')) c
JOIN information_schema.tables t ON t.table_schema = DATABASE() AND t.table_type = 'BASE TABLE'
    AND CAST(t.table_name AS BINARY) = CAST(c.n AS BINARY);
SET SESSION group_concat_max_len = @study_old_limit;
PREPARE study_probe FROM @study_probe;
EXECUTE study_probe;
DEALLOCATE PREPARE study_probe;
