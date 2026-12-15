package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class PostingFlowTest {

    private static final Instant NINE = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant TEN = Instant.parse("2026-12-14T10:00:00Z");

    @Test
    void usesCurrentTimeForFirstTransaction() {
        assertThat(PostingFlow.nextRecordedAt(ChainTip.EMPTY, NINE)).isEqualTo(NINE);
    }

    @Test
    void usesCurrentTimeWhenClockMovedForward() {
        assertThat(PostingFlow.nextRecordedAt(new ChainTip(Hash.GENESIS, NINE), TEN)).isEqualTo(TEN);
    }

    @Test
    void repeatsLatestTimeWhenClockMovedBackwards() {
        assertThat(PostingFlow.nextRecordedAt(new ChainTip(Hash.GENESIS, TEN), NINE)).isEqualTo(TEN);
    }

    @Test
    void cutsCurrentTimeToMicroseconds() {
        Instant now = Instant.parse("2026-12-14T10:00:00.123456789Z");

        assertThat(PostingFlow.nextRecordedAt(ChainTip.EMPTY, now)).isEqualTo("2026-12-14T10:00:00.123456Z");
    }

    @Test
    void repeatsLatestTimeWhenClockMovedWithinSameMicrosecond() {
        Instant latest = Instant.parse("2026-12-14T10:00:00.123456Z");
        Instant now = Instant.parse("2026-12-14T10:00:00.123456999Z");

        assertThat(PostingFlow.nextRecordedAt(new ChainTip(Hash.GENESIS, latest), now)).isEqualTo(latest);
    }
}
