-- H2 测试模型；生产迁移和权限配置须另行验证。
CREATE TABLE msgflow_core_direct (
    pair_key CHAR(64) PRIMARY KEY,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    first_subject VARCHAR(255) NOT NULL,
    second_subject VARCHAR(255) NOT NULL,
    conversation_id VARCHAR(36) NOT NULL,
    UNIQUE (issuer, tenant_id, conversation_id)
);
