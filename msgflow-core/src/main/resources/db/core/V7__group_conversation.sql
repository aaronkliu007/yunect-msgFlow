-- H2 测试模型；真实环境迁移需另行验证。
CREATE TABLE msgflow_core_group (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(36) NOT NULL,
    name VARCHAR(128) NOT NULL,
    owner_subject VARCHAR(255) NOT NULL,
    PRIMARY KEY (issuer,tenant_id,conversation_id)
);
