package io.sentinelflow.ratelimit;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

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
        DefaultRedisScript<List<Object>> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(objectList());
        return script;
    }
}
