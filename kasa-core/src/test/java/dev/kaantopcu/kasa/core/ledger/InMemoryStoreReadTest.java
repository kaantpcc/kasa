package dev.kaantopcu.kasa.core.ledger;

class InMemoryStoreReadTest extends ReadStoreContractTest {

    @Override
    protected LedgerStore createStore() {
        return new LockingLedgerStore();
    }
}
