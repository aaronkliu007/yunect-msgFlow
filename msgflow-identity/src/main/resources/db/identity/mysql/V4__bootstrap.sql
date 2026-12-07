-- MySQL 8 测试模型；专用目标、迁移和初始化前须审阅确认。
CREATE TABLE msgflow_identity_bootstrap (
    lock_id INTEGER NOT NULL PRIMARY KEY,
    sealed BOOLEAN NOT NULL
) ENGINE=InnoDB;
INSERT INTO msgflow_identity_bootstrap (lock_id,sealed) VALUES (1,FALSE);
