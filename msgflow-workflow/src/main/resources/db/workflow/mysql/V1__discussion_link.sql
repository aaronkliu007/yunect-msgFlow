-- MySQL 8 test model; production migration and separate accounts are not provisioned here.
CREATE TABLE msgflow_workflow_link (
    link_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin PRIMARY KEY,
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    project_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    work_item_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    UNIQUE (issuer, tenant_id, project_id, work_item_id)
) ENGINE=InnoDB;
CREATE TABLE msgflow_workflow_link_message (
    link_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    ordinal INTEGER NOT NULL,
    message_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    PRIMARY KEY (link_id, ordinal),
    FOREIGN KEY (link_id) REFERENCES msgflow_workflow_link(link_id)
) ENGINE=InnoDB;
