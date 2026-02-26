package io.sentinelflow.security;

import io.sentinelflow.platform.storage.InMemorySharedStore;
import io.sentinelflow.platform.web.ApiException;
import io.sentinelflow.security.ApiKeyRegistry.NewApiKey;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiKeyRegistryTest {

    private final InMemorySharedStore store = new InMemorySharedStore();
    private final ApiKeyRegistry registry = new ApiKeyRegistry(store, new ObjectMapper());

    @Test
    void theSecretWorksAndIsNotStored() {
        NewApiKey created = registry.create("Shop", null);
        assertEquals(created.apiKey().id(), registry.find(created.secret()).id());
        assertNull(registry.find(created.secret() + "x"));
        assertFalse(store.entries("api-keys").toString().contains(created.secret()));
    }

    @Test
    void regeneratingEndsTheOldSecret() {
        NewApiKey old = registry.create("Shop", null);
        NewApiKey changed = registry.regenerate(old.apiKey().id());
        assertNull(registry.find(old.secret()));
        assertEquals(old.apiKey().id(), registry.find(changed.secret()).id());
    }

    @Test
    void disabledDeletedAndExpiredKeysAreRefused() throws Exception {
        NewApiKey key = registry.create("Shop", null);
        registry.setEnabled(key.apiKey().id(), false);
        assertNull(registry.find(key.secret()));
        registry.setEnabled(key.apiKey().id(), true);
        assertNotNull(registry.find(key.secret()));
        registry.delete(key.apiKey().id());
        assertNull(registry.find(key.secret()));
        assertThrows(ApiException.class, () -> registry.regenerate(key.apiKey().id()));

        NewApiKey shortLived = registry.create("Short", Instant.now().plusMillis(100));
        assertNotNull(registry.find(shortLived.secret()));
        Thread.sleep(150);
        assertNull(registry.find(shortLived.secret()));
        assertThrows(ApiException.class, () -> registry.create("Past", Instant.now().minusSeconds(1)));
    }

    @Test
    void otherInstancesLearnAboutChanges() {
        ApiKeyRegistry other = new ApiKeyRegistry(store, new ObjectMapper());
        NewApiKey key = registry.create("Shop", null);
        other.reload();
        assertNotNull(other.find(key.secret()));
    }
}
