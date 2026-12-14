package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ChainTipTest {

    private static final Instant NINE = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant TEN = Instant.parse("2026-12-14T10:00:00Z");

    @Test
    void usesCurrentTimeForFirstTransaction() {
        assertThat(ChainTip.EMPTY.nextRecordedAt(NINE)).isEqualTo(NINE);
    }

    @Test
    void usesCurrentTimeWhenClockMovedForward() {
        assertThat(new ChainTip(Hash.GENESIS, NINE).nextRecordedAt(TEN)).isEqualTo(TEN);
    }

    @Test
    void repeatsLatestTimeWhenClockMovedBackwards() {
        assertThat(new ChainTip(Hash.GENESIS, TEN).nextRecordedAt(NINE)).isEqualTo(TEN);
    }
}
