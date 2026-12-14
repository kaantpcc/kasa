package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.util.Optional;

// Each method should cost a database one query, or a few for load and append.
// All calls of one change run in one database transaction.
interface WriteStore {

    Optional<AccountState> findAccount(AccountId id);

    void open(Account account);

    void changeStatus(AccountId id, AccountStatus status);

    void markHeld(AccountId id);

    int activeHoldsFrom(AccountId available);

    Posting load(Transaction transaction);

    Optional<PostedTransaction> findPosted(IdempotencyKey key);

    ChainTip chainTip();

    void append(PostedTransaction posted);

    Optional<HoldState> findHold(IdempotencyKey key);

    void remember(Hold hold);

    void settle(Hold hold);
}
