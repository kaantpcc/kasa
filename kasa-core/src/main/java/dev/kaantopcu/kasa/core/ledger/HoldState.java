package dev.kaantopcu.kasa.core.ledger;

import java.util.Objects;

/**
 * What a store knows about a placed hold. See {@link LedgerStore}.
 *
 * @param hold   the hold as it was placed
 * @param active {@code true} until the hold is captured or released
 */
public record HoldState(Hold hold, boolean active) {

    /**
     * Creates a hold state.
     *
     * @param hold   the hold as it was placed
     * @param active {@code true} until the hold is captured or released
     */
    public HoldState {
        Objects.requireNonNull(hold, "hold");
    }
}
