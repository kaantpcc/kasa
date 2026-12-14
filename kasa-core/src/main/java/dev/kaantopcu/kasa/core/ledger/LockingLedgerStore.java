package dev.kaantopcu.kasa.core.ledger;

import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Function;

final class LockingLedgerStore implements LedgerStore {

    private final InMemoryStore store = new InMemoryStore();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    @Override
    public <T> T read(Function<ReadStore, T> query) {
        lock.readLock().lock();
        try {
            return query.apply(store);
        } finally {
            lock.readLock().unlock();
        }
    }

    // There is no rollback in memory, so a change checks every rule before it stores anything.
    @Override
    public void write(Consumer<WriteStore> change) {
        lock.writeLock().lock();
        try {
            change.accept(store);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
