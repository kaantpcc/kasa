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
import dev.kaantopcu.kasa.core.ledger.WriteStore;

import java.sql.Connection;
import java.util.Map;
import java.util.Optional;

final class PostgresWriteStore implements WriteStore {

    private final Sql sql;

    PostgresWriteStore(Connection connection) {
        this.sql = new Sql(connection);
    }

    @Override
    public Optional<AccountState> findAccount(AccountId id) {
        return AccountRows.find(sql, id);
    }

    @Override
    public void open(AccountOpened opened) {
        long position = ChainRows.append(sql, opened);
        AccountRows.insertAccount(sql, position, opened.account());
    }

    @Override
    public void changeStatus(AccountStatusChanged change) {
        long position = ChainRows.append(sql, change);
        AccountRows.insertStatusChange(sql, position, change);
    }

    @Override
    public void markHeld(AccountMarkedHeld marked) {
        long position = ChainRows.append(sql, marked);
        AccountRows.insertMarkingHeld(sql, position, marked.accountId());
    }

    @Override
    public int activeHoldsFrom(AccountId available) {
        return HoldRows.countActiveFrom(sql, available);
    }

    @Override
    public Map<AccountId, AccountState> accountsOf(Transaction transaction) {
        return AccountRows.findAll(sql, transaction);
    }

    @Override
    public Optional<RefundChain> refundChainOf(IdempotencyKey original) {
        return TransactionRows.refundChainOf(sql, original);
    }

    @Override
    public Optional<PostedTransaction> findPosted(IdempotencyKey key) {
        return TransactionRows.find(sql, key);
    }

    @Override
    public ChainTip chainTip() {
        return ChainRows.tip(sql);
    }

    @Override
    public void append(PostedTransaction posted) {
        long position = ChainRows.append(sql, posted);
        TransactionRows.insert(sql, position, posted);
    }

    @Override
    public Optional<HoldState> findHold(IdempotencyKey key) {
        return HoldRows.find(sql, key);
    }

    @Override
    public void remember(Hold hold) {
        HoldRows.insert(sql, hold);
    }

    @Override
    public void settle(Hold hold) {
        HoldRows.settle(sql, hold);
    }
}
