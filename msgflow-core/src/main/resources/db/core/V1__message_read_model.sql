-- 初步读取模型；目前仅经 H2 测试，部署前须针对目标数据库完成迁移和隔离验证。
CREATE TABLE msgflow_core_membership (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    joined_at TIMESTAMP NOT NULL,
    history_visible BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    PRIMARY KEY (issuer, tenant_id, conversation_id, subject_id)
);

CREATE TABLE msgflow_core_message (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    content VARCHAR(1000) NOT NULL,
    sender_subject_id VARCHAR(255) NOT NULL,
    PRIMARY KEY (issuer, tenant_id, conversation_id, message_id)
);

CREATE INDEX msgflow_core_message_history ON msgflow_core_message (issuer, tenant_id, conversation_id, created_at, message_id);
