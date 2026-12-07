-- H2 test model; production migration and account provisioning are separate.
CREATE TABLE msgflow_workflow_creation (
    operation_id VARCHAR(36) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    owner_hash VARCHAR(64) NOT NULL,
    project_id VARCHAR(128) NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    phase VARCHAR(16) NOT NULL
);
CREATE TABLE msgflow_workflow_creation_message (
    operation_id VARCHAR(36) NOT NULL,
    ordinal INTEGER NOT NULL,
    message_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (operation_id, ordinal),
    FOREIGN KEY (operation_id) REFERENCES msgflow_workflow_creation(operation_id)
);
