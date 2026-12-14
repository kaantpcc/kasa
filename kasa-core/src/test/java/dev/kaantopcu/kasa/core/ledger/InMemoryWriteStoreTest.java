package dev.kaantopcu.kasa.core.ledger;

class InMemoryWriteStoreTest extends WriteStoreContractTest {

    @Override
    protected WriteStore createStore() {
        return new InMemoryWriteStore(new AccountRegistry(), new Journal(), new HoldBook());
    }
}
