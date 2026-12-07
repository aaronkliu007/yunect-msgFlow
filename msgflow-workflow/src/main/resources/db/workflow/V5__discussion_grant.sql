-- H2 测试模型，用户确认的草稿文本只用于短期交接。
CREATE TABLE msgflow_workflow_discussion_grant (
 grant_id VARCHAR(36) PRIMARY KEY, issuer VARCHAR(255) NOT NULL, tenant_id VARCHAR(128) NOT NULL,
 subject_id VARCHAR(255) NOT NULL, client_id VARCHAR(128) NOT NULL, conversation_id VARCHAR(128) NOT NULL,
 token_hash VARCHAR(512) NOT NULL, edited_text CLOB NOT NULL, expires_at TIMESTAMP NOT NULL
);
CREATE TABLE msgflow_workflow_discussion_grant_message (
 grant_id VARCHAR(36) NOT NULL, ordinal INTEGER NOT NULL, message_id VARCHAR(128) NOT NULL,
 PRIMARY KEY(grant_id,ordinal), FOREIGN KEY(grant_id) REFERENCES msgflow_workflow_discussion_grant(grant_id)
);
