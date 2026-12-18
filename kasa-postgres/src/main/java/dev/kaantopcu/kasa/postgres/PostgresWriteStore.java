package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainTip;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;

import java.sql.Connection;
import java.util.Optional;

final class PostgresWriteStore {

    private final Sql sql;

    PostgresWriteStore(Connection connection) {
        this.sql = new Sql(connection);
    }

    public Optional<AccountState> findAccount(AccountId id) {
        return AccountRows.find(sql, id);
    }

    public void open(AccountOpened opened) {
        long position = ChainRows.append(sql, opened);
        AccountRows.insertAccount(sql, position, opened.account());
    }

    public void changeStatus(AccountStatusChanged change) {
        long position = ChainRows.append(sql, change);
        AccountRows.insertStatusChange(sql, position, change);
    }

    public void markHeld(AccountMarkedHeld marked) {
        long position = ChainRows.append(sql, marked);
        AccountRows.insertMarkingHeld(sql, position, marked.accountId());
    }

    public Optional<PostedTransaction> findPosted(IdempotencyKey key) {
        return TransactionRows.find(sql, key);
    }

    public ChainTip chainTip() {
        return ChainRows.tip(sql);
    }

    public void append(PostedTransaction posted) {
        long position = ChainRows.append(sql, posted);
        TransactionRows.insert(sql, position, posted);
    }
}
