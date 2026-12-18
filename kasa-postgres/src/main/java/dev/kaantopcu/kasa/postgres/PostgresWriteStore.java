package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;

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
}
