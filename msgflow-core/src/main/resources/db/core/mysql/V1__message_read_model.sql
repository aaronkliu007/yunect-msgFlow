-- MySQL 8 测试模型；生产迁移、连接账号和授权需另行验证。
CREATE TABLE msgflow_core_membership (
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    subject_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    joined_at DATETIME(6) NOT NULL,
    history_visible BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    PRIMARY KEY (issuer, tenant_id, conversation_id, subject_id)
) ENGINE=InnoDB;

CREATE TABLE msgflow_core_message (
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    message_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    content VARCHAR(1000) NOT NULL,
    sender_subject_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    PRIMARY KEY (issuer, tenant_id, conversation_id, message_id)
) ENGINE=InnoDB;

CREATE INDEX msgflow_core_message_history ON msgflow_core_message (issuer, tenant_id, conversation_id, created_at, message_id);
