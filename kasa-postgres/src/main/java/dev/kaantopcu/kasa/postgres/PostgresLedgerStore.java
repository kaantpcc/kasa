package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.LedgerStore;
import dev.kaantopcu.kasa.core.ledger.ReadStore;
import dev.kaantopcu.kasa.core.ledger.WriteStore;

import javax.sql.DataSource;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A {@link LedgerStore} that keeps a ledger in PostgreSQL 15 or later.
 *
 * <pre>{@code
 * Ledger ledger = new StoreLedger(new PostgresLedgerStore(dataSource), Clock.systemUTC());
 * }</pre>
 *
 * <p>The tables live in the {@code kasa} schema and must exist before the store is used. The SQL scripts that
 * create them are in this jar under {@code kasa/schema}. The store only ever inserts rows, so the database user of
 * the application needs no more than {@code USAGE} on the schema and {@code SELECT} and {@code INSERT} on its tables.
 *
 * <p>Each read and each write borrows one connection from the data source and closes it when done, so a
 * connection pool is recommended. A write runs in one transaction. A read runs in a read-only
 * {@code REPEATABLE READ} transaction, so everything it reads comes from one snapshot of the data. The
 * connection's auto-commit setting is put back as it was.
 *
 * <p>A store can be used by many threads at once, and by several applications on the same database. Writes wait
 * for each other and run one at a time, because every record in the chain holds the hash of the one before it.
 * Reads never wait for writes. The waiting uses the PostgreSQL advisory lock {@code 7737592496849184100}, so an
 * application should not use that key for its own locks. By default a write waits as long as it takes;
 * PostgreSQL's {@code lock_timeout} setting limits it, and a write that waits longer throws
 * {@link PostgresStoreException} and changes nothing.
 *
 * <p>If an application hangs or loses its network in the middle of a write, PostgreSQL ends that write after 10
 * seconds without a command, so the others can go on. The interrupted write records nothing. To use another limit,
 * set PostgreSQL's {@code idle_in_transaction_session_timeout} for the database user of the application.
 *
 * <p>This class may change before version 1.0.
 */
public final class PostgresLedgerStore implements LedgerStore {

    private final Transactions transactions;

    /**
     * Creates a store that keeps the ledger in the database behind a data source.
     *
     * @param dataSource where the {@code kasa} tables are
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public PostgresLedgerStore(DataSource dataSource) {
        this.transactions = new Transactions(dataSource);
    }

    /**
     * Runs a query in a read-only transaction that sees one snapshot of the data.
     *
     * @param query the query to run
     * @param <T>   the type of the result
     * @return what the query returned
     * @throws PostgresStoreException if the database cannot complete the transaction
     * @throws NullPointerException   if {@code query} is {@code null}
     */
    @Override
    public <T> T read(Function<ReadStore, T> query) {
        Objects.requireNonNull(query, "query");
        return transactions.inReadOnlyTransaction(connection -> query.apply(new PostgresReadStore(connection)));
    }

    /**
     * Runs a change in one transaction: it is committed when the change returns, and rolled back if the change
     * throws, in which case the same exception is thrown again. It starts when the writes before it have ended. A
     * change must not call this method again, because the inner write would wait for the outer one forever.
     *
     * @param change the change to run
     * @throws PostgresStoreException if the database cannot complete the transaction
     * @throws NullPointerException   if {@code change} is {@code null}
     */
    @Override
    public void write(Consumer<WriteStore> change) {
        Objects.requireNonNull(change, "change");
        transactions.inTransaction(connection -> change.accept(new PostgresWriteStore(connection)));
    }
}
