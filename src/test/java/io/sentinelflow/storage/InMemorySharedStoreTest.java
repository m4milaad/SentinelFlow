package io.sentinelflow.storage;

class InMemorySharedStoreTest extends SharedStoreContract {

    @Override
    SharedStore store() {
        return new InMemorySharedStore();
    }
}
