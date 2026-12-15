package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HoldStateTest {

    @Test
    void rejectsNullHold() {
        assertThatThrownBy(() -> new HoldState(null, true))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hold");
    }
}
