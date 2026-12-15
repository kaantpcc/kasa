package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChainTipTest {

    @Test
    void startsEmptyChainAtGenesis() {
        assertThat(ChainTip.EMPTY).isEqualTo(new ChainTip(Hash.GENESIS, Instant.MIN));
    }

    @Test
    void rejectsNullHash() {
        assertThatThrownBy(() -> new ChainTip(null, Instant.MIN))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hash");
    }

    @Test
    void rejectsNullRecordedAt() {
        assertThatThrownBy(() -> new ChainTip(Hash.GENESIS, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("recordedAt");
    }
}
