-- H2 测试模型；生产迁移和权限配置须另行验证。
CREATE TABLE msgflow_core_directory_admin (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL,
    PRIMARY KEY (issuer,tenant_id,subject_id)
);
