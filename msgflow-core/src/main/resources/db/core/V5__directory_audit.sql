CREATE TABLE msgflow_core_directory_audit (
    event_id VARCHAR(36) PRIMARY KEY,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    actor_subject VARCHAR(255) NOT NULL,
    target_subject VARCHAR(255) NOT NULL,
    action VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP NOT NULL
);
CREATE INDEX idx_directory_audit_tenant_time ON msgflow_core_directory_audit (issuer, tenant_id, occurred_at);
