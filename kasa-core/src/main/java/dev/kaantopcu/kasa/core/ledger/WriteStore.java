package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.util.Map;
import java.util.Optional;

/**
 * The queries and changes a ledger asks its store when it writes.
 *
 * <p>The ledger checks every rule before it calls a method that changes data, so a store saves what it is
 * given without checking it again. Each method should cost the database one query, or a few for
 * {@link #append(PostedTransaction)}. See {@link LedgerStore}.
 */
public interface WriteStore {

    /**
     * Finds an opened account with its status and current balance.
     *
     * @param id the account id
     * @return the account's state, or empty if no account with this id was opened
     */
    Optional<AccountState> findAccount(AccountId id);

    /**
     * Saves a newly opened account with status {@link AccountStatus#OPEN}. If the account is already saved,
     * nothing changes.
     *
     * @param account the account
     */
    void open(Account account);

    /**
     * Changes the status of an opened account.
     *
     * @param id     the account id
     * @param status the new status
     */
    void changeStatus(AccountId id, AccountStatus status);

    /**
     * Remembers that an opened account is the held account of a holdable account.
     *
     * @param id the account id
     */
    void markHeld(AccountId id);

    /**
     * Counts the active holds whose money comes from an account.
     *
     * @param available the id of the holdable account's available account
     * @return the number of holds neither captured nor released
     */
    int activeHoldsFrom(AccountId available);

    /**
     * Finds the opened accounts that a transaction's entries use.
     *
     * @param transaction the transaction about to be recorded
     * @return a new map from account id to state; accounts that were never opened are left out
     */
    Map<AccountId, AccountState> accountsOf(Transaction transaction);

    /**
     * Finds a recorded transaction and every refund of it, including refunds of those refunds.
     *
     * @param original the key of the original transaction
     * @return the refund chain, or empty if no transaction was recorded with this key
     */
    Optional<RefundChain> refundChainOf(IdempotencyKey original);

    /**
     * Finds a recorded transaction by its key.
     *
     * @param key the idempotency key
     * @return the transaction as recorded, or empty if none was recorded with this key
     */
    Optional<PostedTransaction> findPosted(IdempotencyKey key);

    /**
     * Returns the hash and recording time of the latest recorded transaction.
     *
     * @return the tip of the chain, or {@link ChainTip#EMPTY} if nothing was recorded
     */
    ChainTip chainTip();

    /**
     * Saves a transaction that the ledger has checked and stamped, so that it becomes the new tip of the chain
     * and changes the balances of its accounts.
     *
     * @param posted the transaction to save
     */
    void append(PostedTransaction posted);

    /**
     * Finds a hold by its key.
     *
     * @param key the hold's key
     * @return the hold and whether it is still active, or empty if no hold was saved with this key
     */
    Optional<HoldState> findHold(IdempotencyKey key);

    /**
     * Saves a newly placed hold as active. If a hold with the same key is already saved, nothing changes.
     *
     * @param hold the hold
     */
    void remember(Hold hold);

    /**
     * Marks a saved hold as captured or released, so it is no longer active.
     *
     * @param hold the hold
     */
    void settle(Hold hold);
}
