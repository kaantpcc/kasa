package dev.kaantopcu.kasa.core.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ChainLog {

    private final List<ChainRecord> records = new ArrayList<>();

    void add(ChainRecord chainRecord) {
        records.add(chainRecord);
    }

    ChainTip tip() {
        if (records.isEmpty()) {
            return ChainTip.EMPTY;
        }
        ChainRecord latest = records.getLast();
        return new ChainTip(latest.hash(), latest.recordedAt());
    }

    List<ChainRecord> records() {
        return Collections.unmodifiableList(records);
    }
}
