CREATE TABLE msgflow_core_read_state (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    membership_joined_at TIMESTAMP(6) NOT NULL,
    message_at TIMESTAMP(6) NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (issuer, tenant_id, conversation_id, subject_id)
);
