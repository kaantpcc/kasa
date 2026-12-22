package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.BrokenRecord;
import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.Entry;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.ReadStore;
import dev.kaantopcu.kasa.core.ledger.StatementLine;
import dev.kaantopcu.kasa.core.ledger.TrialBalanceLine;
import dev.kaantopcu.kasa.core.money.Money;

import java.sql.Connection;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

final class PostgresReadStore implements ReadStore {

    private static final int CHAIN_PAGE_SIZE = 1000;

    private final Sql sql;

    PostgresReadStore(Connection connection) {
        this.sql = new Sql(connection);
    }

    @Override
    public Optional<AccountState> findAccount(AccountId id) {
        return AccountRows.find(sql, id);
    }

    @Override
    public List<AccountState> accountsWithin(AccountId branch) {
        return AccountRows.findWithin(sql, branch);
    }

    @Override
    public Money balanceBefore(Account account, Instant before) {
        return EntryRows.balanceBefore(sql, account, before);
    }

    @Override
    public List<Entry> entriesOf(Account account) {
        return EntryRows.entriesOf(sql, account);
    }

    @Override
    public List<StatementLine> statementLines(Account account, Instant from, Instant to) {
        return EntryRows.statementLines(sql, account, from, to);
    }

    @Override
    public List<TrialBalanceLine> totalsBefore(Instant before) {
        return EntryRows.totalsBefore(sql, before);
    }

    @Override
    public List<Hold> activeHoldsOn(HoldableAccount account) {
        return HoldRows.activeOn(sql, account);
    }

    @Override
    public Optional<PostedTransaction> findPosted(IdempotencyKey key) {
        return TransactionRows.find(sql, key);
    }

    @Override
    public Iterable<ChainRecord> chain() {
        return new ChainPages(sql, CHAIN_PAGE_SIZE);
    }

    @Override
    public Optional<BrokenRecord> firstMismatchWithChain() {
        Optional<BrokenRecord> wrongBalance = EntryRows.firstWrongBalance(sql)
                .map(position -> new BrokenRecord(position, BrokenRecord.Reason.WRONG_BALANCE));
        Optional<BrokenRecord> wrongHold = HoldRows.firstWrongHold(sql)
                .map(position -> new BrokenRecord(position, BrokenRecord.Reason.WRONG_HOLD));
        return Stream.of(wrongBalance, wrongHold)
                .flatMap(Optional::stream)
                .min(Comparator.comparingLong(BrokenRecord::position));
    }
}
