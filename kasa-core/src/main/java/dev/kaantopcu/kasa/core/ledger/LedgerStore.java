package dev.kaantopcu.kasa.core.ledger;

import java.util.function.Consumer;
import java.util.function.Function;

// Every query sees one consistent state, and every change is stored completely or not at all. The stores
// handed out must not be used after the query or change returns.
interface LedgerStore {

    <T> T read(Function<ReadStore, T> query);

    void write(Consumer<WriteStore> change);
}
