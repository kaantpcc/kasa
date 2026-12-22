package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BrokenRecordTest {

    @Test
    void acceptsFirstPositionOfChain() {
        assertThat(new BrokenRecord(1, BrokenRecord.Reason.UNREADABLE).position()).isEqualTo(1);
    }

    @Test
    void rejectsPositionBeforeFirst() {
        assertThatThrownBy(() -> new BrokenRecord(0, BrokenRecord.Reason.UNREADABLE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Position must be at least 1, got 0");
    }

    @Test
    void rejectsMissingReason() {
        assertThatThrownBy(() -> new BrokenRecord(1, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("reason");
    }
}
