CREATE TABLE account (
    id UUID PRIMARY KEY DEFAULT uuidv7(),
    name VARCHAR(24) NOT NULL,
    qq VARCHAR(10) NOT NULL,
    pwd VARCHAR(16) NOT NULL,
    msid UUID,
    is_slim BOOLEAN NOT NULL DEFAULT TRUE,
    skin TEXT NOT NULL DEFAULT 'https://littleskin.cn/textures/526fe866ed25a7ee1cf894b81a2199aaa03f139803623a25a793f6ae57e22f02',
    cape TEXT,
    CONSTRAINT account_name_unique UNIQUE (name),
    CONSTRAINT account_qq_unique UNIQUE (qq),
    CONSTRAINT account_msid_unique UNIQUE (msid),
    CONSTRAINT account_qq_format CHECK (qq ~ '^[0-9]{5,10}$'),
    CONSTRAINT account_pwd_length CHECK (char_length(pwd) BETWEEN 6 AND 16)
);

CREATE TABLE auth_log (
    id UUID PRIMARY KEY DEFAULT uuidv7(),
    account_id UUID NOT NULL,
    ip INET NOT NULL,
    user_agent TEXT,
    CONSTRAINT auth_log_account_fk
        FOREIGN KEY (account_id)
        REFERENCES account(id)
        ON DELETE CASCADE
);

CREATE INDEX auth_log_account_id_id_idx
    ON auth_log (account_id, id DESC);
