-- H2 测试模型；正式迁移及数据库用户权限需单独制定和验证。
CREATE TABLE msgflow_easemob_account (
    identity_key CHAR(64) NOT NULL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    registered BOOLEAN NOT NULL
);
