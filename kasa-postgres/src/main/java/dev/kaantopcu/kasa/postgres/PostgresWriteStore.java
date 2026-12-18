package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainTip;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.HoldState;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.RefundChain;
import dev.kaantopcu.kasa.core.ledger.Transaction;

import java.sql.Connection;
import java.util.Map;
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

    public int activeHoldsFrom(AccountId available) {
        return HoldRows.countActiveFrom(sql, available);
    }

    public Map<AccountId, AccountState> accountsOf(Transaction transaction) {
        return AccountRows.findAll(sql, transaction);
    }

    public Optional<RefundChain> refundChainOf(IdempotencyKey original) {
        return TransactionRows.refundChainOf(sql, original);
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

    public Optional<HoldState> findHold(IdempotencyKey key) {
        return HoldRows.find(sql, key);
    }

    public void remember(Hold hold) {
        HoldRows.insert(sql, hold);
    }

    public void settle(Hold hold) {
        HoldRows.settle(sql, hold);
    }
}
