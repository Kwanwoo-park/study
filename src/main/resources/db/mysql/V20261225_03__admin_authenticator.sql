CREATE TABLE IF NOT EXISTS admin_authenticator (
    member_id BIGINT NOT NULL PRIMARY KEY,
    encrypted_secret VARCHAR(128) NOT NULL,
    last_step BIGINT NOT NULL,
    CONSTRAINT fk_admin_authenticator_member FOREIGN KEY (member_id)
        REFERENCES member (member_id) ON DELETE CASCADE
) ENGINE=InnoDB;
