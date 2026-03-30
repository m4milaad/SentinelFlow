package io.sentinelflow.platform.storage;

class InMemorySharedStoreTest extends SharedStoreContract {

    @Override
    SharedStore store() {
        return new InMemorySharedStore();
    }
}
