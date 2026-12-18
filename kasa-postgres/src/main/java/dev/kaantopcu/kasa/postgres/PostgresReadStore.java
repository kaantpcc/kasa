package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.ledger.AccountState;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;

final class PostgresReadStore {

    private final Sql sql;

    PostgresReadStore(Connection connection) {
        this.sql = new Sql(connection);
    }

    public Optional<AccountState> findAccount(AccountId id) {
        return AccountRows.find(sql, id);
    }

    public List<AccountState> accountsWithin(AccountId branch) {
        return AccountRows.findWithin(sql, branch);
    }
}
