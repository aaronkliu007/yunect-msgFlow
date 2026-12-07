-- H2 test model; production migration and account provisioning are separate.
CREATE TABLE msgflow_workflow_card (
    issuer VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    project_id VARCHAR(128) NOT NULL,
    work_item_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    message_id VARCHAR(36) NOT NULL,
    publisher_subject VARCHAR(255) NOT NULL,
    published BOOLEAN NOT NULL,
    PRIMARY KEY (issuer, tenant_id, project_id, work_item_id),
    UNIQUE (issuer, tenant_id, conversation_id, message_id)
);
