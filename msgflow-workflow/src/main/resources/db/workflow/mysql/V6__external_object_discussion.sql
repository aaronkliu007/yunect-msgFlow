CREATE TABLE msgflow_workflow_object_link (
    link_id VARCHAR(36) NOT NULL PRIMARY KEY,
    scope_key CHAR(64) NOT NULL UNIQUE,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    product_origin VARCHAR(255) NOT NULL,
    product_tenant_id VARCHAR(128) NOT NULL,
    project_id VARCHAR(128) NOT NULL,
    object_type VARCHAR(32) NOT NULL,
    object_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE msgflow_workflow_object_link_message (
    link_id VARCHAR(36) NOT NULL,
    ordinal INTEGER NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (link_id, ordinal),
    FOREIGN KEY (link_id) REFERENCES msgflow_workflow_object_link(link_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
