DROP TABLE auth_log;

CREATE TABLE auth_log (
    id UUID PRIMARY KEY DEFAULT uuidv7(),
    account_id UUID NOT NULL,
    ip INET NOT NULL,
    hw_spec JSONB,
    CONSTRAINT auth_log_account_fk
        FOREIGN KEY (account_id)
        REFERENCES account(id)
        ON DELETE CASCADE
);

CREATE INDEX auth_log_account_id_id_idx
    ON auth_log (account_id, id DESC);
