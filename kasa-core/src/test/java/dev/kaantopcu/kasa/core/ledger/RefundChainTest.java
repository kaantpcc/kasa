package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundChainTest {

    private static final Transaction ORDER = moneyIn("order-1", "100.00").build();
    private static final Transaction REFUND = moneyOut("refund-1", "10.00").refundOf("order-1").build();

    @Test
    void keepsRefundsWhenGivenListChangesLater() {
        List<Transaction> refunds = new ArrayList<>(List.of(REFUND));
        RefundChain chain = new RefundChain(ORDER, refunds);

        refunds.clear();

        assertThat(chain.refunds()).containsExactly(REFUND);
    }

    @Test
    void doesNotLetRefundsBeChanged() {
        RefundChain chain = new RefundChain(ORDER, List.of(REFUND));

        assertThatThrownBy(() -> chain.refunds().add(REFUND))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullOriginal() {
        assertThatThrownBy(() -> new RefundChain(null, List.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("original");
    }

    @Test
    void rejectsNullRefunds() {
        assertThatThrownBy(() -> new RefundChain(ORDER, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("refunds");
    }
}
