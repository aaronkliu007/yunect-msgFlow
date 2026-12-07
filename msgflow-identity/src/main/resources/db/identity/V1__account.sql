CREATE TABLE msgflow_identity_account (
    tenant_id VARCHAR(128) NOT NULL,
    login_name VARCHAR(255) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    password_hash VARCHAR(512) NOT NULL,
    enabled BOOLEAN NOT NULL,
    record_version BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, login_name),
    UNIQUE (tenant_id, subject_id)
);
