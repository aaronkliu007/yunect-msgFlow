CREATE TABLE msgflow_core_message_order (
 issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 conversation_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
 last_at DATETIME(6) NOT NULL,
 PRIMARY KEY (issuer,tenant_id,conversation_id)
) ENGINE=InnoDB;
