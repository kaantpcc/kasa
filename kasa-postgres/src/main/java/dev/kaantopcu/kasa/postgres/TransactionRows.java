package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.ledger.Entry;
import dev.kaantopcu.kasa.core.ledger.Hash;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.RefundChain;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

final class TransactionRows {

    private static final String INSERT_TRANSACTION = """
            INSERT INTO kasa.transactions
                (position, idempotency_key, requested_value_date, value_date, description, refund_of)
            VALUES (?, ?, ?, ?, ?, ?)
            """;
    private static final String INSERT_ENTRY = """
            INSERT INTO kasa.entries (transaction_position, line, account_id, side, amount, balance_after)
            SELECT ?, ?, ?, ?, ?,
                   coalesce((SELECT e.balance_after FROM kasa.entries e
                             WHERE e.account_id = ?
                             ORDER BY e.transaction_position DESC, e.line DESC LIMIT 1), 0) + ?
            """;
    private static final String SELECT_TRANSACTION = """
            SELECT t.position, t.idempotency_key, t.requested_value_date, t.value_date, t.description, t.refund_of,
                   c.recorded_at, c.previous_hash, c.hash
            FROM kasa.transactions t
            JOIN kasa.chain_records c ON c.position = t.position
            """;
    private static final String FIND_TRANSACTION = SELECT_TRANSACTION + "WHERE t.idempotency_key = ?";
    private static final String FIND_TRANSACTIONS_AT = SELECT_TRANSACTION + "WHERE t.position = ANY (?)";
    private static final String SELECT_ENTRIES = """
            SELECT e.transaction_position, a.id, a.currency, a.normal_balance, a.balance_policy, a.overdraft_limit,
                   e.side, e.amount
            FROM kasa.entries e
            JOIN kasa.accounts a ON a.id = e.account_id
            """;
    private static final String FIND_ENTRIES = SELECT_ENTRIES + """
            WHERE e.transaction_position = ?
            ORDER BY e.line
            """;
    private static final String FIND_ENTRIES_AT = SELECT_ENTRIES + """
            WHERE e.transaction_position = ANY (?)
            ORDER BY e.transaction_position, e.line
            """;
    private static final String REFUND_POSITIONS = """
            WITH RECURSIVE refunds (idempotency_key, position) AS (
                SELECT t.idempotency_key, t.position
                FROM kasa.transactions t
                WHERE t.refund_of = ?
                UNION ALL
                SELECT t.idempotency_key, t.position
                FROM kasa.transactions t
                JOIN refunds r ON t.refund_of = r.idempotency_key
            )
            SELECT position
            FROM refunds
            ORDER BY position
            """;

    private TransactionRows() {
    }

    static void insert(Sql sql, long position, PostedTransaction posted) {
        Transaction transaction = posted.transaction();
        sql.update(INSERT_TRANSACTION, position, transaction.idempotencyKey().value(),
                transaction.valueDate().orElse(null), posted.valueDate(), transaction.description().orElse(null),
                transaction.refundOf().map(IdempotencyKey::value).orElse(null));
        sql.updateAll(INSERT_ENTRY, rowsOf(position, transaction.entries()));
    }

    static Optional<PostedTransaction> find(Sql sql, IdempotencyKey key) {
        return sql.queryForOne(FIND_TRANSACTION, row -> postedOf(row, entriesAt(sql, row.getLong("position"))),
                key.value());
    }

    static Map<Long, PostedTransaction> findAt(Sql sql, Collection<Long> positions) {
        if (positions.isEmpty()) {
            return Map.of();
        }
        Long[] wanted = positions.toArray(Long[]::new);
        Map<Long, List<Entry>> entriesByPosition = sql.queryForList(FIND_ENTRIES_AT,
                        row -> Map.entry(row.getLong("transaction_position"), entryOf(row)), (Object) wanted).stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return sql.queryForList(FIND_TRANSACTIONS_AT, row -> {
                    long position = row.getLong("position");
                    return Map.entry(position, postedOf(row, entriesByPosition.get(position)));
                }, (Object) wanted).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    static Optional<RefundChain> refundChainOf(Sql sql, IdempotencyKey original) {
        return find(sql, original).map(posted -> new RefundChain(posted.transaction(), refundsOf(sql, original)));
    }

    private static List<Transaction> refundsOf(Sql sql, IdempotencyKey original) {
        List<Long> positions = sql.queryForList(REFUND_POSITIONS, row -> row.getLong("position"), original.value());
        Map<Long, PostedTransaction> refunds = findAt(sql, positions);
        return positions.stream()
                .map(position -> refunds.get(position).transaction())
                .toList();
    }

    private static List<Object[]> rowsOf(long position, List<Entry> entries) {
        List<Object[]> rows = new ArrayList<>();
        for (int line = 1; line <= entries.size(); line++) {
            rows.add(rowOf(position, line, entries.get(line - 1)));
        }
        return rows;
    }

    private static Object[] rowOf(long position, int line, Entry entry) {
        String accountId = entry.account().id().value();
        return new Object[] {position, line, accountId, entry.side().name(), entry.amount().amount(),
                accountId, entry.balanceChange().amount()};
    }

    private static List<Entry> entriesAt(Sql sql, long position) {
        return sql.queryForList(FIND_ENTRIES, TransactionRows::entryOf, position);
    }

    private static PostedTransaction postedOf(ResultSet row, List<Entry> entries) throws SQLException {
        Transaction transaction = new Transaction(new IdempotencyKey(row.getString("idempotency_key")), entries,
                Optional.ofNullable(row.getObject("requested_value_date", LocalDate.class)),
                Optional.ofNullable(row.getString("description")),
                Optional.ofNullable(row.getString("refund_of")).map(IdempotencyKey::new));
        return new PostedTransaction(transaction, Sql.instantOf(row, "recorded_at"),
                row.getObject("value_date", LocalDate.class),
                new Hash(row.getString("previous_hash")), new Hash(row.getString("hash")));
    }

    private static Entry entryOf(ResultSet row) throws SQLException {
        Account account = AccountRows.accountOf(row);
        return new Entry(account, new Money(row.getBigDecimal("amount"), account.currency()),
                Side.valueOf(row.getString("side")));
    }
}
