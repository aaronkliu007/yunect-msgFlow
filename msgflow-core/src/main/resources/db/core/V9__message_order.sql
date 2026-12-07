CREATE TABLE msgflow_core_message_order (
 issuer VARCHAR(255) NOT NULL,
 tenant_id VARCHAR(128) NOT NULL,
 conversation_id VARCHAR(128) NOT NULL,
 last_at TIMESTAMP(6) NOT NULL,
 PRIMARY KEY (issuer,tenant_id,conversation_id)
);
