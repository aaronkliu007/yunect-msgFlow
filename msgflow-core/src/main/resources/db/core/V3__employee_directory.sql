-- H2 测试模型；生产迁移和权限配置须另行验证。
CREATE TABLE msgflow_core_employee (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    organization VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL,
    record_version BIGINT NOT NULL,
    PRIMARY KEY (issuer, tenant_id, subject_id)
);
