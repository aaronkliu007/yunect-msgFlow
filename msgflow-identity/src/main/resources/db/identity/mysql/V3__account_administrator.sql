-- MySQL 8 测试模型；首次管理员引导及权限须在执行前审阅确认。
CREATE TABLE msgflow_identity_account_administrator (
    issuer VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    subject_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    enabled BOOLEAN NOT NULL,
    PRIMARY KEY (issuer, tenant_id, subject_id)
) ENGINE=InnoDB;
