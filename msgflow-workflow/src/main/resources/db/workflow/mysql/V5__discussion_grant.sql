-- MySQL 8 测试模型，正式部署前需独立审阅迁移与授权。
CREATE TABLE msgflow_workflow_discussion_grant (
 grant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 subject_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 client_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 token_hash VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, edited_text TEXT NOT NULL, expires_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE msgflow_workflow_discussion_grant_message (
 grant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, ordinal INTEGER NOT NULL,
 message_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 PRIMARY KEY(grant_id,ordinal), FOREIGN KEY(grant_id) REFERENCES msgflow_workflow_discussion_grant(grant_id)
) ENGINE=InnoDB;
