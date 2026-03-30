package io.sentinelflow.platform.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "ratelimiter.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisSharedStore implements SharedStore {

    private static final String PREFIX = "sentinel:";

    private final StringRedisTemplate redis;

    public RedisSharedStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Map<String, String> entries(String hash) {
        return redis.<String, String>opsForHash().entries(PREFIX + hash);
    }

    @Override
    public List<Map<String, String>> entries(List<String> hashes) {
        List<Object> replies = redis.executePipelined((RedisCallback<Object>) connection -> {
            hashes.forEach(hash -> connection.hashCommands().hGetAll(bytes(PREFIX + hash)));
            return null;
        });
        List<Map<String, String>> result = new ArrayList<>(replies.size());
        for (Object reply : replies) {
            Map<String, String> entries = new java.util.HashMap<>();
            ((Map<?, ?>) reply).forEach((field, value) -> entries.put((String) field, (String) value));
            result.add(entries);
        }
        return result;
    }

    @Override
    public void put(String hash, String field, String value) {
        redis.opsForHash().put(PREFIX + hash, field, value);
    }

    @Override
    public boolean remove(String hash, String field) {
        return redis.opsForHash().delete(PREFIX + hash, field) > 0;
    }

    @Override
    public void increment(List<Increment> increments) {
        redis.executePipelined((RedisCallback<Object>) connection -> {
            for (Increment increment : increments) {
                byte[] key = bytes(PREFIX + increment.hash());
                increment.amounts().forEach((field, amount) ->
                    connection.hashCommands().hIncrBy(key, bytes(field), amount));
                connection.keyCommands().pExpire(key, increment.timeToLive().toMillis());
            }
            return null;
        });
    }

    @Override
    public void prepend(String list, List<String> values, int maxSize) {
        if (values.isEmpty()) {
            return;
        }
        redis.opsForList().leftPushAll(PREFIX + list, values);
        redis.opsForList().trim(PREFIX + list, 0, maxSize - 1L);
    }

    @Override
    public List<String> list(String list) {
        List<String> values = redis.opsForList().range(PREFIX + list, 0, -1);
        return values != null ? values : List.of();
    }

    @Override
    public boolean tryLock(String name, Duration timeToLive) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(PREFIX + "lock:" + name, "1", timeToLive));
    }

    @Override
    public void unlock(String name) {
        redis.delete(PREFIX + "lock:" + name);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
