package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresReadStoreHoldsTest extends WriteStoreTestCase {

    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final Account HELD = Account.creditNormal("seller:42:held", TRY, BalancePolicy.nonNegative());
    private static final Account OTHER_HELD = Account.creditNormal("seller:42:reserve", TRY, BalancePolicy.nonNegative());
    private static final HoldableAccount HOLDABLE = new HoldableAccount(WALLET, HELD);
    private static final Money AMOUNT = Money.of("30.00", TRY);

    private PostgresReadStore readStore;
    private long position;

    @BeforeEach
    void openAccounts() {
        readStore = new PostgresReadStore(connection);
        store.open(opening(WALLET, 1));
        store.open(opening(HELD, 2));
        store.open(opening(OTHER_HELD, 3));
        store.markHeld(new AccountMarkedHeld(HELD.id(), RECORDED_AT, hash(3), hash(4)));
        store.markHeld(new AccountMarkedHeld(OTHER_HELD.id(), RECORDED_AT, hash(4), hash(5)));
        position = 5;
    }

    @Test
    void readsActiveHoldsInPlacementOrder() {
        Hold placedFirst = place("payout-b", HOLDABLE);
        Hold settled = place("payout-c", HOLDABLE);
        Hold placedLast = place("payout-a", HOLDABLE);
        append(Transaction.builder("payout-c:release").debit(HELD, AMOUNT).credit(WALLET, AMOUNT).build());
        store.settle(settled);

        assertThat(readStore.activeHoldsOn(HOLDABLE)).containsExactly(placedFirst, placedLast);
    }

    @Test
    void readsOnlyHoldsIntoTheGivenHeldAccount() {
        Hold hold = place("payout-1", HOLDABLE);
        place("payout-2", new HoldableAccount(WALLET, OTHER_HELD));

        assertThat(readStore.activeHoldsOn(HOLDABLE)).containsExactly(hold);
    }

    @Test
    void readsNoActiveHoldsOfAccountWithoutHolds() {
        assertThat(readStore.activeHoldsOn(HOLDABLE)).isEmpty();
    }

    @Test
    void findsRecordedTransactionByItsKey() {
        PostedTransaction posted = append(Transaction.builder("payout-1")
                .debit(WALLET, AMOUNT)
                .credit(HELD, AMOUNT)
                .valueDate(LocalDate.of(2026, 12, 17))
                .description("Weekly payout")
                .build());

        assertThat(readStore.findPosted(new IdempotencyKey("payout-1"))).contains(posted);
        assertThat(readStore.findPosted(new IdempotencyKey("payout-2"))).isEmpty();
    }

    private Hold place(String key, HoldableAccount account) {
        Hold hold = new Hold(new IdempotencyKey(key), account, AMOUNT);
        append(Transaction.builder(key).debit(account.available(), AMOUNT).credit(account.held(), AMOUNT).build());
        store.remember(hold);
        return hold;
    }

    private PostedTransaction append(Transaction transaction) {
        position++;
        PostedTransaction posted = new PostedTransaction(transaction, RECORDED_AT, LocalDate.of(2026, 12, 18),
                hash(position - 1), hash(position));
        store.append(posted);
        return posted;
    }
}
