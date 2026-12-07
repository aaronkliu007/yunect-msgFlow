-- H2 test model; production migration and account provisioning are separate.
CREATE TABLE msgflow_workflow_link (
    link_id VARCHAR(36) PRIMARY KEY,
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    project_id VARCHAR(128) NOT NULL,
    work_item_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    UNIQUE (issuer, tenant_id, project_id, work_item_id)
);
CREATE TABLE msgflow_workflow_link_message (
    link_id VARCHAR(36) NOT NULL,
    ordinal INTEGER NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (link_id, ordinal),
    FOREIGN KEY (link_id) REFERENCES msgflow_workflow_link(link_id)
);
