package io.sentinelflow.ratelimit;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Bridges Spring Data Redis's runtime {@code List.class} result token to a
 * parameterized result type without leaking raw types into rate limiter code.
 */
final class RedisScriptResultTypes {

    private RedisScriptResultTypes() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static Class<List<Object>> objectList() {
        return (Class) List.class;
    }

    static RedisScript<List<Object>> load(String path) {
        try {
            // As text: a script with a location looks for changes of the file on every call
            return new DefaultRedisScript<>(new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8), objectList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
