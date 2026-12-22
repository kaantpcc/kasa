CREATE SCHEMA IF NOT EXISTS kasa;

CREATE TABLE kasa.chain_records (
    position      bigint      PRIMARY KEY CHECK (position > 0),
    kind          text        NOT NULL CHECK (kind IN ('transaction', 'account-opened', 'account-status-changed',
                                                       'account-marked-held')),
    recorded_at   timestamptz NOT NULL,
    previous_hash text        NOT NULL UNIQUE CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    hash          text        NOT NULL CHECK (hash ~ '^[0-9a-f]{64}$'),
    UNIQUE (position, kind)
);

CREATE INDEX chain_records_by_time ON kasa.chain_records (recorded_at, position);

CREATE TABLE kasa.accounts (
    position        bigint  PRIMARY KEY,
    kind            text    NOT NULL GENERATED ALWAYS AS ('account-opened') STORED,
    id              text COLLATE "C" NOT NULL UNIQUE,
    currency        text    NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    normal_balance  text    NOT NULL CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    balance_policy  text    NOT NULL CHECK (balance_policy IN ('unlimited', 'non-negative', 'overdraft')),
    overdraft_limit numeric CHECK (overdraft_limit > 0),
    CHECK ((balance_policy = 'overdraft') = (overdraft_limit IS NOT NULL)),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE TABLE kasa.account_status_changes (
    position   bigint PRIMARY KEY,
    kind       text   NOT NULL GENERATED ALWAYS AS ('account-status-changed') STORED,
    account_id text COLLATE "C" NOT NULL REFERENCES kasa.accounts (id),
    status     text   NOT NULL CHECK (status IN ('OPEN', 'FROZEN', 'CLOSED')),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE INDEX account_status_changes_by_account ON kasa.account_status_changes (account_id, position);

CREATE TABLE kasa.held_accounts (
    position   bigint PRIMARY KEY,
    kind       text   NOT NULL GENERATED ALWAYS AS ('account-marked-held') STORED,
    account_id text COLLATE "C" NOT NULL UNIQUE REFERENCES kasa.accounts (id),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE TABLE kasa.transactions (
    position             bigint PRIMARY KEY,
    kind                 text   NOT NULL GENERATED ALWAYS AS ('transaction') STORED,
    idempotency_key      text COLLATE "C" NOT NULL UNIQUE,
    requested_value_date date,
    value_date           date   NOT NULL,
    description          text,
    refund_of            text COLLATE "C" REFERENCES kasa.transactions (idempotency_key),
    FOREIGN KEY (position, kind) REFERENCES kasa.chain_records (position, kind)
);

CREATE INDEX transactions_by_refunded ON kasa.transactions (refund_of) WHERE refund_of IS NOT NULL;

CREATE TABLE kasa.entries (
    transaction_position bigint  NOT NULL REFERENCES kasa.transactions (position),
    line                 integer NOT NULL CHECK (line > 0),
    account_id           text COLLATE "C" NOT NULL REFERENCES kasa.accounts (id),
    side                 text    NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    amount               numeric NOT NULL CHECK (amount > 0),
    balance_after        numeric NOT NULL,
    PRIMARY KEY (transaction_position, line)
);

CREATE INDEX entries_by_account ON kasa.entries (account_id, transaction_position, line);

CREATE TABLE kasa.holds (
    idempotency_key      text COLLATE "C" PRIMARY KEY REFERENCES kasa.transactions (idempotency_key),
    available_account_id text COLLATE "C" NOT NULL REFERENCES kasa.accounts (id),
    held_account_id      text COLLATE "C" NOT NULL REFERENCES kasa.held_accounts (account_id),
    amount               numeric NOT NULL CHECK (amount > 0),
    CHECK (available_account_id <> held_account_id)
);

CREATE INDEX holds_by_account ON kasa.holds (available_account_id, held_account_id);

CREATE TABLE kasa.hold_settlements (
    hold_key   text COLLATE "C" PRIMARY KEY REFERENCES kasa.holds (idempotency_key),
    settled_by text COLLATE "C" NOT NULL REFERENCES kasa.transactions (idempotency_key),
    CHECK (settled_by IN (hold_key || ':capture', hold_key || ':release'))
);
