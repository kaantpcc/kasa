CREATE TABLE kasa.chain_records (
    position      bigint      PRIMARY KEY CHECK (position > 0),
    kind          text        NOT NULL CHECK (kind IN ('transaction', 'account-opened', 'account-status-changed',
                                                       'account-marked-held')),
    recorded_at   timestamptz NOT NULL,
    previous_hash char(64)    NOT NULL UNIQUE CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    hash          char(64)    NOT NULL UNIQUE CHECK (hash ~ '^[0-9a-f]{64}$'),
    UNIQUE (position, kind)
);

CREATE TABLE kasa.accounts (
    position        bigint  PRIMARY KEY,
    kind            text    NOT NULL GENERATED ALWAYS AS ('account-opened') STORED,
    id              text    NOT NULL UNIQUE,
    currency        char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    normal_balance  text    NOT NULL CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    balance_policy  text    NOT NULL CHECK (balance_policy IN ('unlimited', 'non-negative', 'overdraft')),
    overdraft_limit numeric CHECK (overdraft_limit > 0),
    CHECK ((balance_policy = 'overdraft') = (overdraft_limit IS NOT NULL)),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE TABLE kasa.account_status_changes (
    position   bigint PRIMARY KEY,
    kind       text   NOT NULL GENERATED ALWAYS AS ('account-status-changed') STORED,
    account_id text   NOT NULL REFERENCES kasa.accounts (id),
    status     text   NOT NULL CHECK (status IN ('OPEN', 'FROZEN', 'CLOSED')),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE INDEX account_status_changes_by_account ON kasa.account_status_changes (account_id, position);

CREATE TABLE kasa.held_accounts (
    position   bigint PRIMARY KEY,
    kind       text   NOT NULL GENERATED ALWAYS AS ('account-marked-held') STORED,
    account_id text   NOT NULL UNIQUE REFERENCES kasa.accounts (id),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);
