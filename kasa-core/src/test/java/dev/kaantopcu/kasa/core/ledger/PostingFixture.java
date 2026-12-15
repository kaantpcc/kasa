package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class PostingFixture {

    static final Account CUSTOMER_PAYMENTS = account("customer-payments", Side.DEBIT, BalancePolicy.unlimited());
    static final Account SELLER_WALLET = account("seller:42:wallet", Side.CREDIT, BalancePolicy.nonNegative());

    private PostingFixture() {
    }

    static Posting posting(Transaction transaction, AccountState... states) {
        return new Posting(transaction, byId(states), Optional.empty());
    }

    static Posting refundPosting(Transaction refund, Transaction original, List<Transaction> refundChain,
                                 AccountState... states) {
        return new Posting(refund, byId(states), Optional.of(new RefundLimits(new RefundChain(original, refundChain))));
    }

    static AccountState open(Account account, String balance) {
        return state(account, AccountStatus.OPEN, balance);
    }

    static AccountState state(Account account, AccountStatus status, String balance) {
        return new AccountState(account, status, false, lira(balance));
    }

    static AccountState held(Account account, String balance) {
        return new AccountState(account, AccountStatus.OPEN, true, lira(balance));
    }

    static Transaction.Builder moneyIn(String key, String amount) {
        return Transaction.builder(key)
                .debit(CUSTOMER_PAYMENTS, lira(amount))
                .credit(SELLER_WALLET, lira(amount));
    }

    static Transaction.Builder moneyOut(String key, String amount) {
        return Transaction.builder(key)
                .debit(SELLER_WALLET, lira(amount))
                .credit(CUSTOMER_PAYMENTS, lira(amount));
    }

    static PostedTransaction append(WriteStore store, Transaction transaction, Instant recordedAt) {
        LocalDate valueDate = LocalDate.ofInstant(recordedAt, ZoneOffset.UTC);
        Hash previousHash = store.chainTip().hash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOfTransaction(transaction, recordedAt, valueDate));
        PostedTransaction posted = new PostedTransaction(transaction, recordedAt, valueDate, previousHash, hash);
        store.append(posted);
        return posted;
    }

    static AccountOpened openAccount(WriteStore store, Account account, Instant recordedAt) {
        Hash previousHash = store.chainTip().hash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOfOpening(account, recordedAt));
        AccountOpened opened = new AccountOpened(account, recordedAt, previousHash, hash);
        store.open(opened);
        return opened;
    }

    static AccountStatusChanged changeStatus(WriteStore store, AccountId id, AccountStatus status, Instant recordedAt) {
        Hash previousHash = store.chainTip().hash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOfStatusChange(id, status, recordedAt));
        AccountStatusChanged change = new AccountStatusChanged(id, status, recordedAt, previousHash, hash);
        store.changeStatus(change);
        return change;
    }

    static AccountMarkedHeld markHeld(WriteStore store, AccountId id, Instant recordedAt) {
        Hash previousHash = store.chainTip().hash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOfMarkingHeld(id, recordedAt));
        AccountMarkedHeld marked = new AccountMarkedHeld(id, recordedAt, previousHash, hash);
        store.markHeld(marked);
        return marked;
    }

    static Account account(String id, Side normalBalance, BalancePolicy balancePolicy) {
        return new Account(new AccountId(id), Currency.getInstance("TRY"), normalBalance, balancePolicy);
    }

    static Money lira(String amount) {
        return Money.of(amount, Currency.getInstance("TRY"));
    }

    private static Map<AccountId, AccountState> byId(AccountState... states) {
        Map<AccountId, AccountState> statesById = new HashMap<>();
        for (AccountState state : states) {
            statesById.put(state.account().id(), state);
        }
        return statesById;
    }
}
