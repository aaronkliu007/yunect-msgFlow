CREATE TABLE msgflow_core_message_mention (
 issuer VARCHAR(255) NOT NULL,
 tenant_id VARCHAR(128) NOT NULL,
 conversation_id VARCHAR(128) NOT NULL,
 message_id VARCHAR(128) NOT NULL,
 recipient_hash CHAR(64) NOT NULL,
 recipient_subject VARCHAR(255) NOT NULL,
 PRIMARY KEY (issuer,tenant_id,conversation_id,message_id,recipient_hash)
);
CREATE INDEX msgflow_core_mention_recipient ON msgflow_core_message_mention (issuer,tenant_id,recipient_hash);
