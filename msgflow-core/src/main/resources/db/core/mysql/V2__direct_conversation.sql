-- MySQL 8 测试模型；生产迁移和权限配置须另行验证。
CREATE TABLE msgflow_core_direct (
    pair_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    first_subject VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    second_subject VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    conversation_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    UNIQUE (issuer, tenant_id, conversation_id)
) ENGINE=InnoDB;
