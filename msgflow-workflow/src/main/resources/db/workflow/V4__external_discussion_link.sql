-- H2 测试模型：分别记录消息产品与目标产品的范围。
CREATE TABLE msgflow_workflow_external_link (
    link_id VARCHAR(36) PRIMARY KEY,
    scope_key CHAR(64) NOT NULL UNIQUE,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    product_origin VARCHAR(255) NOT NULL,
    product_tenant_id VARCHAR(128) NOT NULL,
    project_id VARCHAR(128) NOT NULL,
    work_item_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL
);
CREATE TABLE msgflow_workflow_external_link_message (
    link_id VARCHAR(36) NOT NULL,
    ordinal INTEGER NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (link_id,ordinal),
    FOREIGN KEY (link_id) REFERENCES msgflow_workflow_external_link(link_id)
);
