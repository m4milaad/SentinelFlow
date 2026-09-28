package io.sentinelflow.client;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Checks the rate limit before the method runs. Over the limit it throws a {@link RateLimitExceededException},
 * which Spring MVC answers with 429 and Retry-After.
 *
 * <p>Works on Spring beans that are called from outside, like {@code @Transactional}. Not for reactive code: the
 * check blocks the thread.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {

    /** An expression for the key that may use the parameters: {@code "'login:' + #username"}. */
    String key();

    int tokens() default 1;
}
