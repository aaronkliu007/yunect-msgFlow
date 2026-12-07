CREATE TABLE msgflow_identity_account_administrator (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL,
    PRIMARY KEY (issuer, tenant_id, subject_id)
);
