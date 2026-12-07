CREATE TABLE msgflow_identity_bootstrap (
    lock_id INTEGER PRIMARY KEY,
    sealed BOOLEAN NOT NULL
);
INSERT INTO msgflow_identity_bootstrap (lock_id,sealed) VALUES (1,FALSE);
