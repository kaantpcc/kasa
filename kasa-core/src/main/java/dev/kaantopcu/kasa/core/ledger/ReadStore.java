package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

// Each method should cost a database one query, however many accounts it covers.
interface ReadStore {

    Optional<AccountState> findAccount(AccountId id);

    List<AccountState> accountsWithin(AccountId branch);

    Money balanceBefore(Account account, Instant before);

    List<Entry> entriesOf(Account account);

    List<StatementLine> statementLines(Account account, Instant from, Instant to);

    List<TrialBalanceLine> totalsBefore(Instant before);

    List<Hold> activeHoldsOn(HoldableAccount account);

    Optional<PostedTransaction> findPosted(IdempotencyKey key);

    Iterable<PostedTransaction> chain();
}
