package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.money.CurrencyMismatchException;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Objects;

/**
 * What a store knows about an opened account. See {@link LedgerStore}.
 *
 * @param account the account as it was opened
 * @param status  its current status
 * @param held    whether it is the held account of a holdable account
 * @param balance its current balance, in its normal direction
 */
public record AccountState(Account account, AccountStatus status, boolean held, Money balance) {

    /**
     * Creates an account state.
     *
     * @param account the account as it was opened
     * @param status  its current status
     * @param held    whether it is the held account of a holdable account
     * @param balance its current balance, in its normal direction
     * @throws CurrencyMismatchException if {@code balance} is not in the account's currency
     */
    public AccountState {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(balance, "balance");
        if (!account.currency().equals(balance.currency())) {
            throw new CurrencyMismatchException(account.currency(), balance.currency());
        }
    }
}
