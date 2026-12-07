-- 环信模块 MySQL 建表候选；部署前审阅，应用不会自动执行。
CREATE TABLE msgflow_easemob_account (
    identity_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    registered BOOLEAN NOT NULL,
    PRIMARY KEY (identity_key),
    UNIQUE KEY uk_easemob_account_username (username)
) ENGINE=InnoDB;
