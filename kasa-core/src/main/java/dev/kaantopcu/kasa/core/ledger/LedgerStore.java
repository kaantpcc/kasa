package dev.kaantopcu.kasa.core.ledger;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Where a ledger keeps its data, such as memory or a database.
 *
 * <p>This is for writing a new kind of storage; code that only uses a ledger does not need it. The ledger
 * decides every rule itself and only asks the store to load and save data.
 *
 * <p>Implementations must be safe to use from several threads. A query must see one consistent state, and
 * a change must be stored completely or not at all: if {@code change} throws, nothing it wrote may remain.
 * The {@link ReadStore} and {@link WriteStore} handed to the callback must not be used after it returns.
 *
 * <p>Implementations may change before version 1.0.
 */
public interface LedgerStore {

    /**
     * Runs a query against one consistent state of the stored data.
     *
     * @param query the query to run
     * @param <T>   the type of the result
     * @return what the query returned
     */
    <T> T read(Function<ReadStore, T> query);

    /**
     * Runs a change that is stored completely or not at all.
     *
     * <p>Changes must run one at a time, or appear to: a change never sees half of another change.
     *
     * @param change the change to run
     */
    void write(Consumer<WriteStore> change);
}
