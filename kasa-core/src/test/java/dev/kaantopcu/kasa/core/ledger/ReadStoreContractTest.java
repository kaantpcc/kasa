package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.state;
import static org.assertj.core.api.Assertions.assertThat;

abstract class ReadStoreContractTest {

    private static final Instant NINE = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant TEN = Instant.parse("2026-12-14T10:00:00Z");
    private static final Instant ELEVEN = Instant.parse("2026-12-14T11:00:00Z");
    private static final Account HELD = account("seller:42:held", Side.CREDIT, BalancePolicy.nonNegative());
    private static final Account OTHER_SELLER = account("seller:421:wallet", Side.CREDIT, BalancePolicy.nonNegative());
    private static final HoldableAccount SELLER = new HoldableAccount(SELLER_WALLET, HELD);

    private LedgerStore store;
    private List<AccountOpened> openings;

    protected abstract LedgerStore createStore();

    @BeforeEach
    void createStoreWithOpenAccounts() {
        store = createStore();
        store.write(data -> openings = List.of(
                PostingFixture.openAccount(data, CUSTOMER_PAYMENTS, NINE),
                PostingFixture.openAccount(data, SELLER_WALLET, NINE),
                PostingFixture.openAccount(data, HELD, NINE),
                PostingFixture.openAccount(data, OTHER_SELLER, NINE)));
    }

    @Test
    void findsOpenedAccountWithItsStatusAndBalance() {
        append(moneyIn("order-1", "100.00").build(), NINE);
        store.write(data -> PostingFixture.changeStatus(data, SELLER_WALLET.id(), AccountStatus.FROZEN, NINE));

        reading(data -> assertThat(data.findAccount(SELLER_WALLET.id()))
                .contains(state(SELLER_WALLET, AccountStatus.FROZEN, "100.00")));
    }

    @Test
    void findsNothingForBranchThatIsNotAnAccount() {
        reading(data -> assertThat(data.findAccount(new AccountId("seller:42"))).isEmpty());
    }

    @Test
    void readsEveryAccountOfBranchWithItsBalance() {
        append(moneyIn("order-1", "100.00").build(), NINE);

        reading(data -> assertThat(data.accountsWithin(new AccountId("seller:42")))
                .containsExactlyInAnyOrder(open(SELLER_WALLET, "100.00"), open(HELD, "0.00")));
    }

    @Test
    void readsNoAccountsOfUnknownBranch() {
        reading(data -> assertThat(data.accountsWithin(new AccountId("seller:4"))).isEmpty());
    }

    @Test
    void readsEntriesInPostingOrder() {
        Transaction first = moneyIn("order-1", "100.00").build();
        Transaction second = moneyOut("payout-1", "40.00").build();
        append(first, NINE);
        append(second, TEN);

        reading(data -> assertThat(data.entriesOf(SELLER_WALLET))
                .containsExactly(first.entries().getLast(), second.entries().getFirst()));
        reading(data -> assertThat(data.entriesOf(HELD)).isEmpty());
    }

    @Test
    void leavesOutEntriesRecordedAtTheBoundary() {
        append(moneyIn("order-1", "100.00").build(), NINE);
        append(moneyIn("order-2", "50.00").build(), TEN);

        reading(data -> assertThat(data.balanceBefore(SELLER_WALLET, NINE)).isEqualTo(lira("0.00")));
        reading(data -> assertThat(data.balanceBefore(SELLER_WALLET, TEN)).isEqualTo(lira("100.00")));
        reading(data -> assertThat(data.balanceBefore(SELLER_WALLET, ELEVEN)).isEqualTo(lira("150.00")));
    }

    @Test
    void readsStatementLinesOfPeriodWithRunningBalance() {
        append(moneyIn("order-1", "100.00").build(), NINE);
        append(moneyOut("payout-1", "40.00").build(), TEN);
        append(moneyIn("order-2", "5.00").build(), ELEVEN);

        reading(data -> assertThat(data.statementLines(SELLER_WALLET, TEN, ELEVEN))
                .extracting(StatementLine::balanceAfter)
                .containsExactly(lira("60.00")));
    }

    @Test
    void totalsDebitsAndCreditsOfEveryAccountBeforeBoundary() {
        append(moneyIn("order-1", "100.00").build(), NINE);
        append(moneyOut("payout-1", "40.00").build(), NINE);
        append(moneyIn("order-2", "5.00").build(), TEN);

        reading(data -> assertThat(data.totalsBefore(TEN)).containsExactlyInAnyOrder(
                new TrialBalanceLine(CUSTOMER_PAYMENTS, lira("100.00"), lira("40.00")),
                new TrialBalanceLine(SELLER_WALLET, lira("40.00"), lira("100.00")),
                new TrialBalanceLine(HELD, lira("0.00"), lira("0.00")),
                new TrialBalanceLine(OTHER_SELLER, lira("0.00"), lira("0.00"))));
    }

    @Test
    void readsOnlyActiveHoldsInPlacementOrder() {
        Hold settled = holdOf("payout-1-hold");
        Hold second = holdOf("payout-2-hold");
        Hold third = holdOf("payout-3-hold");
        store.write(data -> {
            PostingFixture.markHeld(data, HELD.id(), NINE);
            for (Hold hold : List.of(settled, second, third)) {
                PostingFixture.append(data, hold.place(), NINE);
                data.remember(hold);
            }
            PostingFixture.append(data, settled.release(), TEN);
            data.settle(settled);
        });

        reading(data -> assertThat(data.activeHoldsOn(SELLER)).containsExactly(second, third));
    }

    @Test
    void readsWholeChainInRecordingOrder() {
        List<ChainRecord> expected = new ArrayList<>(openings);
        expected.add(append(moneyIn("order-1", "100.00").build(), NINE));
        store.write(data -> expected.add(PostingFixture.changeStatus(data, SELLER_WALLET.id(), AccountStatus.FROZEN, TEN)));
        expected.add(append(moneyIn("order-2", "50.00").build(), TEN));

        reading(data -> assertThat(data.chain()).containsExactlyElementsOf(expected));
    }

    @Test
    void agreesWithChainAboutEverythingItSaved() {
        append(moneyIn("order-1", "100.00").build(), NINE);
        append(moneyOut("payout-1", "30.00").build(), TEN);
        append(moneyIn("order-2", "50.00").build(), ELEVEN);

        reading(data -> assertThat(data.firstMismatchWithChain()).isEmpty());
    }

    private void reading(Consumer<ReadStore> assertions) {
        store.read(data -> {
            assertions.accept(data);
            return true;
        });
    }

    private PostedTransaction append(Transaction transaction, Instant recordedAt) {
        store.write(data -> PostingFixture.append(data, transaction, recordedAt));
        return store.read(data -> data.findPosted(transaction.idempotencyKey()).orElseThrow());
    }

    private static Hold holdOf(String key) {
        return new Hold(new IdempotencyKey(key), SELLER, lira("30.00"));
    }
}
