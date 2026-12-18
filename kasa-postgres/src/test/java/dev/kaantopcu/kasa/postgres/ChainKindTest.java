package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChainKindTest {

    @ParameterizedTest
    @EnumSource(ChainKind.class)
    void readsBackEveryKindFromItsStoredName(ChainKind kind) {
        assertThat(ChainKind.stored(kind.storedName())).isEqualTo(kind);
    }

    @Test
    void rejectsUnknownStoredName() {
        assertThatThrownBy(() -> ChainKind.stored("account-renamed"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown chain record kind account-renamed");
    }
}
