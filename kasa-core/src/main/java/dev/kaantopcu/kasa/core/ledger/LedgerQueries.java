package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.CurrencyMismatchException;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

final class LedgerQueries {

    private final ReadStore store;

    LedgerQueries(ReadStore store) {
        this.store = store;
    }

    Money balance(Account account) {
        return openedStateOf(account).balance();
    }

    AccountStatus status(Account account) {
        return openedStateOf(account).status();
    }

    Money totalBalance(HoldableAccount account) {
        return balance(account.available()).add(balance(account.held()));
    }

    Money balanceAsOf(Account account, Instant asOf) {
        return store.balanceBefore(openedStateOf(account).account(), asOf);
    }

    List<Entry> entries(Account account) {
        return store.entriesOf(openedStateOf(account).account());
    }

    Statement statement(Account account, Instant from, Instant to) {
        Account opened = openedStateOf(account).account();
        requireOrderedPeriod(from, to);
        Money openingBalance = store.balanceBefore(opened, from);
        List<StatementLine> lines = store.statementLines(opened, from, to);
        Money closingBalance = lines.isEmpty() ? openingBalance : lines.getLast().balanceAfter();
        return new Statement(openingBalance, lines, closingBalance);
    }

    List<Hold> activeHolds(HoldableAccount account) {
        openedStateOf(account.available());
        return store.activeHoldsOn(account);
    }

    Money balanceUnder(AccountId branch) {
        List<AccountState> accounts = store.accountsWithin(branch);
        if (accounts.isEmpty()) {
            throw new AccountNotOpenException(branch);
        }
        requireSummable(branch, accounts);
        Money total = Money.zero(accounts.getFirst().account().currency());
        for (AccountState state : accounts) {
            total = total.add(state.balance());
        }
        return total;
    }

    TrialBalance trialBalance(Instant asOf) {
        return new TrialBalance(store.totalsBefore(asOf));
    }

    Optional<BrokenRecord> verifyChain() {
        return firstBrokenInChain().or(store::firstMismatchWithChain);
    }

    private Optional<BrokenRecord> firstBrokenInChain() {
        try {
            return HashChain.firstBrokenLink(store.chain());
        } catch (UnreadableRecordException e) {
            return Optional.of(new BrokenRecord(e.position(), BrokenRecord.Reason.UNREADABLE));
        }
    }

    private AccountState openedStateOf(Account account) {
        AccountState opened = store.findAccount(account.id())
                .orElseThrow(() -> new AccountNotOpenException(account.id()));
        AccountRules.requireSameDefinition(opened.account(), account);
        return opened;
    }

    private static void requireOrderedPeriod(Instant from, Instant to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Statement period must not end before it starts, got %s to %s"
                    .formatted(from, to));
        }
    }

    private static void requireSummable(AccountId branch, List<AccountState> accounts) {
        Account first = accounts.getFirst().account();
        for (AccountState state : accounts) {
            Account account = state.account();
            if (!account.currency().equals(first.currency())) {
                throw new CurrencyMismatchException(first.currency(), account.currency());
            }
            if (account.normalBalance() != first.normalBalance()) {
                throw new MixedNormalBalanceException(branch);
            }
        }
    }
}
