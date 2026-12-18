package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;

enum ChainKind {

    TRANSACTION("transaction"),
    ACCOUNT_OPENED("account-opened"),
    ACCOUNT_STATUS_CHANGED("account-status-changed"),
    ACCOUNT_MARKED_HELD("account-marked-held");

    private final String storedName;

    ChainKind(String storedName) {
        this.storedName = storedName;
    }

    static ChainKind of(ChainRecord chainRecord) {
        return switch (chainRecord) {
            case PostedTransaction posted -> TRANSACTION;
            case AccountOpened opened -> ACCOUNT_OPENED;
            case AccountStatusChanged changed -> ACCOUNT_STATUS_CHANGED;
            case AccountMarkedHeld marked -> ACCOUNT_MARKED_HELD;
        };
    }

    static ChainKind stored(String storedName) {
        for (ChainKind kind : values()) {
            if (kind.storedName.equals(storedName)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown chain record kind " + storedName);
    }

    String storedName() {
        return storedName;
    }
}
