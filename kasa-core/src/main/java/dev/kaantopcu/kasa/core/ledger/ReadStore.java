package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The queries a ledger asks its store when it reads.
 *
 * <p>Each method should cost the database one query, however many accounts it covers. See
 * {@link LedgerStore}.
 */
public interface ReadStore {

    /**
     * Finds an opened account with its status and current balance.
     *
     * @param id the account id
     * @return the account's state, or empty if no account with this id was opened
     */
    Optional<AccountState> findAccount(AccountId id);

    /**
     * Returns every opened account whose id is the branch or sits under it.
     *
     * @param branch the branch id, for example {@code seller:42}
     * @return the accounts' states, empty if there are none
     * @see AccountId#isWithin(AccountId)
     */
    List<AccountState> accountsWithin(AccountId branch);

    /**
     * Returns the balance of an account from the transactions recorded before a time.
     *
     * @param account the account
     * @param before  the time; a transaction recorded exactly then is left out
     * @return the balance, in the account's normal direction
     */
    Money balanceBefore(Account account, Instant before);

    /**
     * Returns every entry of an account, in the order the transactions were recorded.
     *
     * @param account the account
     * @return the entries, empty if there are none
     */
    List<Entry> entriesOf(Account account);

    /**
     * Returns the statement lines of an account for transactions recorded from {@code from} (inclusive) to
     * {@code to} (exclusive), in recording order.
     *
     * @param account the account
     * @param from    the start of the period, inclusive
     * @param to      the end of the period, exclusive
     * @return the lines, each with the balance after it
     */
    List<StatementLine> statementLines(Account account, Instant from, Instant to);

    /**
     * Returns the debit and credit totals of every opened account from the transactions recorded before a
     * time, including accounts with no transactions.
     *
     * @param before the time; a transaction recorded exactly then is left out
     * @return one line per opened account
     */
    List<TrialBalanceLine> totalsBefore(Instant before);

    /**
     * Returns the holds on an account that are neither captured nor released, in the order they were placed.
     *
     * @param account the holdable account
     * @return the active holds, empty if there are none
     */
    List<Hold> activeHoldsOn(HoldableAccount account);

    /**
     * Finds a recorded transaction by its key.
     *
     * @param key the idempotency key
     * @return the transaction as recorded, or empty if none was recorded with this key
     */
    Optional<PostedTransaction> findPosted(IdempotencyKey key);

    /**
     * Returns every record of the hash chain, in the order they were recorded.
     *
     * <p>If the data stored for a record no longer forms one, reading it from the iterator throws
     * {@link UnreadableRecordException}, after every record before it was returned. A problem with the storage
     * itself, such as a lost connection, must throw something else.
     *
     * @return the records; the first one's previous hash is {@link Hash#GENESIS}
     */
    Iterable<ChainRecord> chain();

    /**
     * Compares the data a store keeps next to the chain, so that it can answer quickly, with the records in the
     * chain. An example is the balance after each entry. The ledger calls this only after it found the chain intact.
     *
     * @return the first record that the other data does not agree with, or empty if all of it agrees or if nothing
     *         outside this program can change it
     */
    Optional<BrokenRecord> firstMismatchWithChain();
}
