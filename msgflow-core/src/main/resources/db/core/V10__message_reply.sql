CREATE TABLE msgflow_core_message_reply (
 issuer VARCHAR(255) NOT NULL,
 tenant_id VARCHAR(128) NOT NULL,
 conversation_id VARCHAR(128) NOT NULL,
 message_id VARCHAR(128) NOT NULL,
 referenced_message_id VARCHAR(128) NOT NULL,
 PRIMARY KEY (issuer,tenant_id,conversation_id,message_id)
);
