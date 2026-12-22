-- %1$d sellers and %2$d sales of 100.00, one record per second. Every tenth sale goes to seller 0.
-- The hashes are only placeholders, so verifyChain() fails on this ledger.
-- Foreign keys are not checked while filling, which saves about a third of the time.

SET session_replication_role = replica;

CREATE TEMPORARY TABLE sales AS
SELECT sale,
       1 + %1$d + sale AS position,
       'seller:' || CASE WHEN sale %% 10 = 0 THEN 0 ELSE 1 + sale %% (%1$d - 1) END || ':wallet' AS wallet
FROM generate_series(1, %2$d) AS sale;

INSERT INTO kasa.chain_records (position, kind, recorded_at, previous_hash, hash)
SELECT position,
       CASE WHEN position <= 1 + %1$d THEN 'account-opened' ELSE 'transaction' END,
       timestamptz '2026-01-01T00:00:00Z' + position * interval '1 second',
       lpad(to_hex(position - 1), 64, '0'),
       lpad(to_hex(position), 64, '0')
FROM generate_series(1, 1 + %1$d + %2$d) AS position;

INSERT INTO kasa.accounts (position, id, currency, normal_balance, balance_policy)
VALUES (1, 'payments', 'TRY', 'DEBIT', 'unlimited');

INSERT INTO kasa.accounts (position, id, currency, normal_balance, balance_policy)
SELECT 2 + seller, 'seller:' || seller || ':wallet', 'TRY', 'CREDIT', 'non-negative'
FROM generate_series(0, %1$d - 1) AS seller;

INSERT INTO kasa.transactions (position, idempotency_key, value_date)
SELECT position, 'sale-' || sale, date '2026-01-01'
FROM sales;

INSERT INTO kasa.entries (transaction_position, line, account_id, side, amount, balance_after)
SELECT position, 1, 'payments', 'DEBIT', 100.00, sale * 100.00
FROM sales
UNION ALL
SELECT position, 2, wallet, 'CREDIT', 100.00, 100.00 * row_number() OVER (PARTITION BY wallet ORDER BY sale)
FROM sales
ORDER BY 1, 2;
