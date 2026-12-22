package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.ChainTip;
import dev.kaantopcu.kasa.core.ledger.Hash;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

final class ChainRows {

    private static final String APPEND = """
            INSERT INTO kasa.chain_records (position, kind, recorded_at, previous_hash, hash)
            SELECT coalesce(max(position), 0) + 1, ?, ?, ?, ?
            FROM kasa.chain_records
            RETURNING position
            """;
    private static final String TIP = """
            SELECT hash, recorded_at
            FROM kasa.chain_records
            ORDER BY position DESC
            LIMIT 1
            """;
    private static final String PAGE = """
            SELECT c.position, c.kind, c.recorded_at, c.previous_hash, c.hash,
                   a.id, a.currency, a.normal_balance, a.balance_policy, a.overdraft_limit,
                   s.account_id AS changed_account_id, s.status,
                   h.account_id AS held_account_id
            FROM kasa.chain_records c
            LEFT JOIN kasa.accounts a ON a.position = c.position
            LEFT JOIN kasa.account_status_changes s ON s.position = c.position
            LEFT JOIN kasa.held_accounts h ON h.position = c.position
            WHERE c.position > ?
            ORDER BY c.position
            LIMIT ?
            """;

    private ChainRows() {
    }

    static long append(Sql sql, ChainRecord chainRecord) {
        return sql.queryForOne(APPEND, row -> row.getLong("position"), ChainKind.of(chainRecord).storedName(),
                        chainRecord.recordedAt(), chainRecord.previousHash().value(), chainRecord.hash().value())
                .orElseThrow();
    }

    static ChainTip tip(Sql sql) {
        return sql.queryForOne(TIP, row -> new ChainTip(new Hash(row.getString("hash")), Sql.instantOf(row, "recorded_at")))
                .orElse(ChainTip.EMPTY);
    }

    static ChainPage pageAfter(Sql sql, long position, int size) {
        List<PageRow> rows = sql.queryForList(PAGE, ChainRows::pageRowOf, position, size);
        Map<Long, PostedTransaction> transactions = TransactionRows.findAt(sql,
                rows.stream().filter(PageRow::isTransaction).map(PageRow::position).toList());
        List<ChainRecord> records = rows.stream()
                .map(row -> row.accountChange().orElseGet(() -> requireStored(transactions.get(row.position()))))
                .toList();
        return new ChainPage(records, rows.isEmpty() ? position : rows.getLast().position());
    }

    private static PostedTransaction requireStored(PostedTransaction posted) {
        return Objects.requireNonNull(posted, "transaction");
    }

    private static PageRow pageRowOf(ResultSet row) throws SQLException {
        long position = row.getLong("position");
        Instant recordedAt = Sql.instantOf(row, "recorded_at");
        Hash previousHash = new Hash(row.getString("previous_hash"));
        Hash hash = new Hash(row.getString("hash"));
        Optional<ChainRecord> accountChange = switch (ChainKind.stored(row.getString("kind"))) {
            case TRANSACTION -> Optional.empty();
            case ACCOUNT_OPENED -> Optional.of(
                    new AccountOpened(AccountRows.accountOf(row), recordedAt, previousHash, hash));
            case ACCOUNT_STATUS_CHANGED -> Optional.of(new AccountStatusChanged(
                    new AccountId(row.getString("changed_account_id")), AccountStatus.valueOf(row.getString("status")),
                    recordedAt, previousHash, hash));
            case ACCOUNT_MARKED_HELD -> Optional.of(new AccountMarkedHeld(
                    new AccountId(row.getString("held_account_id")), recordedAt, previousHash, hash));
        };
        return new PageRow(position, accountChange);
    }

    record ChainPage(List<ChainRecord> records, long lastPosition) {
    }

    private record PageRow(long position, Optional<ChainRecord> accountChange) {

        boolean isTransaction() {
            return accountChange.isEmpty();
        }
    }
}
