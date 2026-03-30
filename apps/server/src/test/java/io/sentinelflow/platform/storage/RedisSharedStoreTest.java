package io.sentinelflow.platform.storage;

import io.sentinelflow.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = "ratelimiter.redis.enabled=true")
@Import(TestcontainersConfiguration.class)
class RedisSharedStoreTest extends SharedStoreContract {

    @Autowired
    private RedisSharedStore redisStore;

    @Override
    SharedStore store() {
        return redisStore;
    }
}
