package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.ledger.Entry;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.StatementLine;
import dev.kaantopcu.kasa.core.ledger.TrialBalanceLine;
import dev.kaantopcu.kasa.core.money.Money;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class EntryRows {

    // Recording times never go back, so a time can be turned into a position, and entries are indexed by position.
    private static final String LAST_POSITION_BEFORE = """
            (SELECT position FROM kasa.chain_records
             WHERE recorded_at < ?
             ORDER BY recorded_at DESC, position DESC
             LIMIT 1)
            """;
    private static final String BALANCE_BEFORE = """
            SELECT balance_after
            FROM kasa.entries
            WHERE account_id = ? AND transaction_position <= %s
            ORDER BY transaction_position DESC, line DESC
            LIMIT 1
            """.formatted(LAST_POSITION_BEFORE);
    private static final String ENTRIES = """
            SELECT e.side, e.amount
            FROM kasa.entries e
            WHERE e.account_id = ?
            ORDER BY e.transaction_position, e.line
            """;
    private static final String STATEMENT = """
            SELECT transaction_position, side, amount, balance_after
            FROM kasa.entries
            WHERE account_id = ? AND transaction_position > coalesce(%1$s, 0) AND transaction_position <= %1$s
            ORDER BY transaction_position, line
            """.formatted(LAST_POSITION_BEFORE);
    private static final String TOTALS = """
            SELECT a.id, a.currency, a.normal_balance, a.balance_policy, a.overdraft_limit,
                   coalesce(sum(e.amount) FILTER (WHERE e.side = 'DEBIT'), 0) AS debits,
                   coalesce(sum(e.amount) FILTER (WHERE e.side = 'CREDIT'), 0) AS credits
            FROM kasa.accounts a
            LEFT JOIN (kasa.entries e
                       JOIN kasa.chain_records c ON c.position = e.transaction_position AND c.recorded_at < ?)
                   ON e.account_id = a.id
            GROUP BY a.position
            ORDER BY a.position
            """;
    private static final String FIRST_WRONG_BALANCE = """
            SELECT transaction_position
            FROM (SELECT e.transaction_position, e.balance_after,
                         coalesce(lag(e.balance_after) OVER (PARTITION BY e.account_id
                                                             ORDER BY e.transaction_position, e.line), 0)
                             + CASE WHEN e.side = a.normal_balance THEN e.amount ELSE -e.amount END AS expected_balance
                  FROM kasa.entries e
                  JOIN kasa.accounts a ON a.id = e.account_id) AS balances
            WHERE balance_after <> expected_balance
            ORDER BY transaction_position
            LIMIT 1
            """;

    private EntryRows() {
    }

    static Money balanceBefore(Sql sql, Account account, Instant before) {
        BigDecimal balance = sql.queryForOne(BALANCE_BEFORE, row -> row.getBigDecimal("balance_after"),
                        account.id().value(), Sql.timeBound(before))
                .orElse(BigDecimal.ZERO);
        return new Money(balance, account.currency());
    }

    static List<Entry> entriesOf(Sql sql, Account account) {
        return sql.queryForList(ENTRIES, row -> entryOf(row, account), account.id().value());
    }

    static List<StatementLine> statementLines(Sql sql, Account account, Instant from, Instant to) {
        List<Line> lines = sql.queryForList(STATEMENT, row -> lineOf(row, account),
                account.id().value(), Sql.timeBound(from), Sql.timeBound(to));
        Map<Long, PostedTransaction> postedByPosition =
                TransactionRows.findAt(sql, lines.stream().map(Line::position).distinct().toList());
        return lines.stream()
                .map(line -> new StatementLine(postedByPosition.get(line.position()), line.entry(), line.balanceAfter()))
                .toList();
    }

    static List<TrialBalanceLine> totalsBefore(Sql sql, Instant before) {
        return sql.queryForList(TOTALS, EntryRows::totalsOf, Sql.timeBound(before));
    }

    static Optional<Long> firstWrongBalance(Sql sql) {
        return sql.queryForOne(FIRST_WRONG_BALANCE, row -> row.getLong("transaction_position"));
    }

    private static Entry entryOf(ResultSet row, Account account) throws SQLException {
        return new Entry(account, new Money(row.getBigDecimal("amount"), account.currency()),
                Side.valueOf(row.getString("side")));
    }

    private static Line lineOf(ResultSet row, Account account) throws SQLException {
        return new Line(row.getLong("transaction_position"), entryOf(row, account),
                new Money(row.getBigDecimal("balance_after"), account.currency()));
    }

    private static TrialBalanceLine totalsOf(ResultSet row) throws SQLException {
        Account account = AccountRows.accountOf(row);
        return new TrialBalanceLine(account, new Money(row.getBigDecimal("debits"), account.currency()),
                new Money(row.getBigDecimal("credits"), account.currency()));
    }

    private record Line(long position, Entry entry, Money balanceAfter) {
    }
}
