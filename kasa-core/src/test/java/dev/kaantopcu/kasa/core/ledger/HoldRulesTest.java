package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.Test;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.held;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.posting;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HoldRulesTest {

    private static final Account HELD = account("seller:42:held", Side.CREDIT, BalancePolicy.nonNegative());
    private static final Hold HOLD = new Hold(
            new IdempotencyKey("payout-1-hold"), new HoldableAccount(SELLER_WALLET, HELD), lira("300.00"));

    @Test
    void acceptsPostingThatTouchesNoHeldAccount() {
        Posting posting = posting(moneyIn("order-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), open(SELLER_WALLET, "0.00"));

        assertThatCode(() -> HoldRules.requireOutsideHolds(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsPostingThatTouchesHeldAccount() {
        Posting posting = posting(moneyIn("order-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), held(SELLER_WALLET, "0.00"));

        assertThatThrownBy(() -> HoldRules.requireOutsideHolds(posting))
                .isInstanceOf(HeldAccountPostingException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void doesNotTreatUnopenedAccountAsHeld() {
        Posting posting = posting(moneyIn("order-1", "100.00").build());

        assertThatCode(() -> HoldRules.requireOutsideHolds(posting)).doesNotThrowAnyException();
    }

    @Test
    void acceptsEmptyAccountAsNewHeldAccount() {
        assertThatCode(() -> HoldRules.requireEmptyWhenFirstHeld(open(HELD, "0.00"), HELD))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsAccountWithMoneyAsNewHeldAccount() {
        assertThatThrownBy(() -> HoldRules.requireEmptyWhenFirstHeld(open(HELD, "20.00"), HELD))
                .isInstanceOf(HeldAccountNotEmptyException.class)
                .hasMessage("Held account seller:42:held must start with a zero balance, got 20.00 TRY");
    }

    @Test
    void acceptsMoneyInAccountThatIsAlreadyHeld() {
        assertThatCode(() -> HoldRules.requireEmptyWhenFirstHeld(held(HELD, "300.00"), HELD))
                .doesNotThrowAnyException();
    }

    @Test
    void leavesAccountOpenedWithAnotherDefinitionToDefinitionCheck() {
        Account openedAccount = account("seller:42:held", Side.CREDIT, BalancePolicy.unlimited());

        assertThatCode(() -> HoldRules.requireEmptyWhenFirstHeld(open(openedAccount, "20.00"), HELD))
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsSettlingActiveHold() {
        assertThatCode(() -> HoldRules.requireUnsettled(new HoldState(HOLD, true))).doesNotThrowAnyException();
    }

    @Test
    void rejectsSettlingHoldThatIsNoLongerActive() {
        assertThatThrownBy(() -> HoldRules.requireUnsettled(new HoldState(HOLD, false)))
                .isInstanceOf(HoldAlreadySettledException.class)
                .hasMessageContaining("payout-1-hold");
    }
}
