CREATE TABLE IF NOT EXISTS chat_device (
    session_id VARCHAR(36) PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    platform VARCHAR(12) NOT NULL,
    app_version VARCHAR(40) NOT NULL,
    os_version VARCHAR(60) NOT NULL,
    label VARCHAR(80) NOT NULL,
    notify_chat BOOLEAN NOT NULL DEFAULT TRUE,
    notify_call BOOLEAN NOT NULL DEFAULT TRUE,
    share_presence BOOLEAN NOT NULL DEFAULT FALSE,
    seen_at BIGINT NOT NULL,
    INDEX ix_chat_device_owner(owner_id)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_change_cursor (
    owner_id BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_change (
    owner_id BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    room_key VARCHAR(128) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    message_key VARCHAR(128),
    actor VARCHAR(100),
    own_event BOOLEAN NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY(owner_id, revision),
    INDEX ix_chat_change_expiry(created_at)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_cloud_draft (
    owner_id BIGINT NOT NULL,
    room_key VARCHAR(128) NOT NULL,
    content VARCHAR(255) NOT NULL,
    revision BIGINT NOT NULL,
    changed_at BIGINT NOT NULL,
    PRIMARY KEY(owner_id,room_key)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_call_identity (
    call_key VARCHAR(128) PRIMARY KEY,
    started_at BIGINT NOT NULL,
    INDEX ix_chat_call_identity_time(started_at)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_call_log (
    owner_id BIGINT NOT NULL,
    call_key VARCHAR(128) NOT NULL,
    room_key VARCHAR(128) NOT NULL,
    video BOOLEAN NOT NULL,
    outgoing BOOLEAN NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    started_at BIGINT NOT NULL,
    answered_at BIGINT,
    ended_at BIGINT,
    last_seen BIGINT NOT NULL,
    recoveries INT NOT NULL DEFAULT 0,
    device_count INT NOT NULL DEFAULT 0,
    rtt_ms INT,
    loss_percent DOUBLE,
    PRIMARY KEY(owner_id,call_key),
    INDEX ix_chat_call_id(call_key),
    INDEX ix_chat_call_start(owner_id,started_at),
    INDEX ix_chat_call_expiry(ended_at,last_seen)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_attachment (
    file_key VARCHAR(36) PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    room_key VARCHAR(128) NOT NULL,
    display_name VARCHAR(160) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    bytes_total BIGINT NOT NULL,
    bytes_saved BIGINT NOT NULL,
    ready BOOLEAN NOT NULL,
    expires_at BIGINT NOT NULL,
    INDEX ix_chat_file_room(room_key,ready,expires_at)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS chat_client_issue (
    issue_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    platform VARCHAR(12) NOT NULL,
    app_version VARCHAR(40) NOT NULL,
    category VARCHAR(40) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX ix_chat_issue_time(created_at)
) ENGINE=InnoDB;
