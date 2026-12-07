-- MySQL 8 测试模型，不自动执行生产迁移。
CREATE TABLE msgflow_core_refresh_outbox (
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    message_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    available_at DATETIME(6) NOT NULL,
    attempt_count INTEGER NOT NULL,
    lease_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    lease_until DATETIME(6),
    UNIQUE KEY uq_refresh_message (issuer,tenant_id,conversation_id,message_id),
    INDEX idx_refresh_outbox_available (available_at,event_id)
) ENGINE=InnoDB;
