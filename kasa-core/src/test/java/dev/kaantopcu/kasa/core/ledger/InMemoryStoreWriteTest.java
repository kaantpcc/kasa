package dev.kaantopcu.kasa.core.ledger;

class InMemoryStoreWriteTest extends WriteStoreContractTest {

    @Override
    protected WriteStore createStore() {
        return new InMemoryStore();
    }
}
