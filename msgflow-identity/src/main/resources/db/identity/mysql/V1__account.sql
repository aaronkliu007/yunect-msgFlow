-- MySQL 8 测试模型；真实目标、迁移和账号权限须单独审阅确认。
CREATE TABLE msgflow_identity_account (
    tenant_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    login_name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    subject_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    password_hash VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enabled BOOLEAN NOT NULL,
    record_version BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, login_name),
    UNIQUE KEY uq_identity_subject (tenant_id, subject_id)
) ENGINE=InnoDB;
