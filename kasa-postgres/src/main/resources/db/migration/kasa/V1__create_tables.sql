CREATE TABLE kasa.chain_records (
    position      bigint      PRIMARY KEY CHECK (position > 0),
    kind          text        NOT NULL CHECK (kind IN ('transaction', 'account-opened', 'account-status-changed',
                                                       'account-marked-held')),
    recorded_at   timestamptz NOT NULL,
    previous_hash char(64)    NOT NULL UNIQUE CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    hash          char(64)    NOT NULL UNIQUE CHECK (hash ~ '^[0-9a-f]{64}$')
);
