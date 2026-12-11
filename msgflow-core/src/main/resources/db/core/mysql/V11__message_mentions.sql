CREATE TABLE msgflow_core_message_mention (
 issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 message_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 recipient_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recipient_subject VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 PRIMARY KEY (issuer,tenant_id,conversation_id,message_id,recipient_hash),
 INDEX msgflow_core_mention_recipient (issuer,tenant_id,recipient_hash)
) ENGINE=InnoDB;
