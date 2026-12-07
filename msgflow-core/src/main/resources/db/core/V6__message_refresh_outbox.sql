-- 本地测试模型，正式迁移与部署须单独验证。
CREATE TABLE msgflow_core_refresh_outbox (
    event_id VARCHAR(36) PRIMARY KEY,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    available_at TIMESTAMP NOT NULL,
    attempt_count INTEGER NOT NULL,
    lease_token VARCHAR(36),
    lease_until TIMESTAMP,
    UNIQUE (issuer,tenant_id,conversation_id,message_id)
);
CREATE INDEX idx_refresh_outbox_available ON msgflow_core_refresh_outbox (available_at,event_id);
