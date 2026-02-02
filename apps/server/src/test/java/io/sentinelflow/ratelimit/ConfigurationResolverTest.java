package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.RateLimiterConfiguration.KeyConfig;
import io.sentinelflow.ratelimit.api.ConfigurationResponse;
import io.sentinelflow.schedule.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ConfigurationResolverTest {

    private final RateLimiterConfiguration configuration = new RateLimiterConfiguration();
    private final ConfigurationResolver resolver = new ConfigurationResolver(configuration);

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties
    static class Binding {
    }

    private static KeyConfig limit(int capacity, int refillRate) {
        KeyConfig limit = new KeyConfig();
        limit.setCapacity(capacity);
        limit.setRefillRate(refillRate);
        return limit;
    }

    private static KeyConfig limit(RateLimitAlgorithm algorithm, Integer windowSeconds) {
        KeyConfig limit = new KeyConfig();
        limit.setAlgorithm(algorithm);
        limit.setWindowSeconds(windowSeconds);
        return limit;
    }

    @BeforeEach
    void setUp() {
        configuration.setAlgorithm(RateLimitAlgorithm.SLIDING_WINDOW);
        configuration.setWindowSeconds(30);

        KeyConfig premium = limit(20, 5);
        premium.setCleanupIntervalMs(30_000L);
        KeyConfig unusable = limit(-1, 0);
        unusable.setCleanupIntervalMs(0L);
        KeyConfig shadow = limit(0, 0);
        shadow.setTestMode(true);
        configuration.setKeys(Map.of(
            "premium_user", premium,
            "semi_premium", limit(15, 0),
            "user:special", limit(50, 25),
            "unusable", unusable,
            "shadow", shadow,
            "other_algorithm", limit(RateLimitAlgorithm.TOKEN_BUCKET, null),
            "same_algorithm", limit(RateLimitAlgorithm.SLIDING_WINDOW, null),
            "own_window", limit(null, 5)));
        configuration.setPatterns(Map.of(
            "user:*", limit(30, 10),
            "user:vip:*", limit(31, 10),
            "api:v1:*", limit(100, 50),
            "*:admin", limit(1000, 100),
            "a:*", limit(61, 1),
            "*:z", limit(62, 1),
            "api.v1.*", limit(40, 0),
            "test[a-z]*", limit(41, 0)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "-", textBlock = """
        # key,           capacity, refill, cleanup, algorithm,      testMode, window
        unknown_key,     10,       2,      60000,   SLIDING_WINDOW, false,    30
        premium_user,    20,       5,      30000,   SLIDING_WINDOW, false,    30
        semi_premium,    15,       2,      60000,   SLIDING_WINDOW, false,    30
        unusable,        10,       2,      60000,   SLIDING_WINDOW, false,    30
        shadow,          10,       2,      60000,   SLIDING_WINDOW, true,     30
        other_algorithm, 10,       2,      60000,   TOKEN_BUCKET,   false,    -
        same_algorithm,  10,       2,      60000,   SLIDING_WINDOW, false,    -
        own_window,      10,       2,      60000,   SLIDING_WINDOW, false,    5
        user:special,    50,       25,     60000,   SLIDING_WINDOW, false,    30
        user:123,        30,       10,     60000,   SLIDING_WINDOW, false,    30
        user:vip:1,      31,       10,     60000,   SLIDING_WINDOW, false,    30
        api:v1:users,    100,      50,     60000,   SLIDING_WINDOW, false,    30
        system:admin,    1000,     100,    60000,   SLIDING_WINDOW, false,    30
        a:z,             61,       1,      60000,   SLIDING_WINDOW, false,    30
        api.v1.users,    40,       2,      60000,   SLIDING_WINDOW, false,    30
        'test[a-z]abc',  41,       2,      60000,   SLIDING_WINDOW, false,    30
        apixv1xusers,    10,       2,      60000,   SLIDING_WINDOW, false,    30
        testaabc,        10,       2,      60000,   SLIDING_WINDOW, false,    30
        """)
    void aKeyGetsItsOwnLimitThenTheLongestPatternThenTheDefault(
            String key, int capacity, int refillRate, long cleanup, RateLimitAlgorithm algorithm, boolean testMode,
            Integer windowSeconds) {
        assertEquals(new RateLimitConfig(capacity, refillRate, cleanup, algorithm, testMode, windowSeconds),
            resolver.resolveConfig(key));
    }

    @Test
    void aStarAloneMatchesEveryKey() {
        configuration.setPatterns(Map.of("*", limit(5, 1)));
        assertEquals(5, resolver.resolveConfig("any_key_here").getCapacity());
    }

    @Test
    void testModeOfTheDefaultIsNotInheritedByOwnLimits() {
        configuration.setTestMode(true);
        assertTrue(resolver.resolveConfig("unknown_key").isTestMode());
        assertFalse(resolver.resolveConfig("premium_user").isTestMode());
    }

    @Test
    void aScheduleComesBeforeEverythingAndIsNotCached() {
        RateLimitConfig scheduled = new RateLimitConfig(3, 1);
        ScheduleService schedules = mock(ScheduleService.class);
        when(schedules.limitsFor("premium_user")).thenReturn(scheduled, (RateLimitConfig) null);
        resolver.setSchedules(schedules);

        assertEquals(scheduled, resolver.resolveConfig("premium_user"));
        assertEquals(0, resolver.getCacheSize());
        assertEquals(20, resolver.resolveConfig("premium_user").getCapacity());
    }

    @Test
    void anAnswerIsKeptUntilTheCacheIsCleared() {
        assertEquals(30, resolver.resolveConfig("user:123").getCapacity());
        resolver.resolveConfig("user:456");
        configuration.setPatterns(Map.of());

        assertEquals(30, resolver.resolveConfig("user:123").getCapacity());
        assertEquals(2, resolver.getCacheSize());
        resolver.clearCache();
        assertEquals(0, resolver.getCacheSize());
        assertEquals(10, resolver.resolveConfig("user:123").getCapacity());
    }

    @Test
    void theCacheDoesNotGrowWithoutLimit() {
        for (int i = 0; i < 10_000; i++) {
            resolver.resolveConfig("key" + i);
        }
        assertEquals(10_000, resolver.getCacheSize());
        resolver.resolveConfig("one more");
        assertEquals(1, resolver.getCacheSize());
    }

    @Test
    void theLimitsCannotBeChangedThroughWhatIsRead() {
        assertThrows(UnsupportedOperationException.class, () -> configuration.getKeys().clear());
        assertThrows(UnsupportedOperationException.class, () -> configuration.getPatterns().clear());
    }

    @Test
    void randomKeysAndPatternsResolveLikeABruteForceSearch() {
        Random random = new Random(42);
        for (int round = 0; round < 500; round++) {
            Map<String, KeyConfig> keys = new HashMap<>();
            Map<String, KeyConfig> patterns = new HashMap<>();
            for (int i = random.nextInt(4); i > 0; i--) {
                keys.put(word(random, "ab:"), limit(random.nextInt(100), 1));
            }
            for (int i = random.nextInt(8); i > 0; i--) {
                patterns.put(word(random, "ab:*"), limit(random.nextInt(100), 1));
            }
            configuration.setKeys(keys);
            configuration.setPatterns(patterns);
            resolver.clearCache();

            for (int i = 0; i < 20; i++) {
                String key = word(random, "ab:");
                KeyConfig own = keys.get(key);
                if (own == null) {
                    String best = null;
                    for (String pattern : patterns.keySet()) {
                        String regex = Stream.of(pattern.split("\\*", -1)).map(Pattern::quote).collect(joining(".*"));
                        if (key.matches(regex) && (best == null || pattern.length() > best.length()
                                || pattern.length() == best.length() && pattern.compareTo(best) > 0)) {
                            best = pattern;
                        }
                    }
                    own = patterns.get(best);
                }
                int expected = own == null || own.getCapacity() == 0 ? 10 : own.getCapacity();
                assertEquals(expected, resolver.resolveConfig(key).getCapacity(),
                    key + " with keys " + keys.keySet() + " and patterns " + patterns.keySet());
            }
        }
    }

    private static String word(Random random, String alphabet) {
        StringBuilder word = new StringBuilder();
        for (int i = random.nextInt(5); i >= 0; i--) {
            word.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return word.toString();
    }

    @Test
    void whileLimitsAreReplacedNoRequestSeesAMixture() {
        RateLimitConfig one = new RateLimitConfig(1, 1, 1000, RateLimitAlgorithm.TOKEN_BUCKET, false, null);
        RateLimitConfig two = new RateLimitConfig(2, 2, 2000, RateLimitAlgorithm.FIXED_WINDOW, false, 2);
        Map<String, KeyConfig> inherits = Map.of("k", limit(0, 0));
        Map<String, KeyConfig> inheritsToo = Map.of("p*", limit(0, 0));
        configuration.replace(one, inherits, inheritsToo);
        AtomicBoolean done = new AtomicBoolean();

        List<CompletableFuture<Void>> readers = Stream.of("k", "p1", "other")
            .map(key -> CompletableFuture.runAsync(() -> {
                while (!done.get()) {
                    resolver.clearCache();
                    RateLimitConfig seen = resolver.resolveConfig(key);
                    assertTrue(seen.equals(one) || seen.equals(two), () -> key + " saw " + seen);
                }
            })).toList();
        CompletableFuture<Void> reporter = CompletableFuture.runAsync(() -> {
            while (!done.get()) {
                ConfigurationResponse seen = configuration.describe();
                // The second set has no keys
                assertEquals(seen.getCapacity() == 1 ? 1 : 0, seen.getKeyConfigs().size());
                assertEquals(seen.getCapacity(), seen.getRefillRate());
            }
        });
        for (int i = 0; i < 20_000; i++) {
            configuration.replace(i % 2 == 0 ? two : one, i % 2 == 0 ? Map.of() : inherits, inheritsToo);
            resolver.clearCache();
        }
        done.set(true);
        readers.forEach(CompletableFuture::join);
        reporter.join();
    }

    @Test
    void theLimitsAreReadFromTheProperties() {
        new ApplicationContextRunner()
            .withUserConfiguration(Binding.class, RateLimiterConfiguration.class)
            .withPropertyValues("ratelimiter.capacity=7", "ratelimiter.cleanup-interval-ms=500",
                "ratelimiter.keys.vip.capacity=9", "ratelimiter.patterns.[api*].capacity=11")
            .run(context -> {
                ConfigurationResolver bound =
                    new ConfigurationResolver(context.getBean(RateLimiterConfiguration.class));
                assertEquals(new RateLimitConfig(9, 2, 500), bound.resolveConfig("vip"));
                assertEquals(11, bound.resolveConfig("api:x").getCapacity());
                assertEquals(7, bound.resolveConfig("other").getCapacity());
            });
    }

    @Test
    void aCleanupIntervalBelowOneStopsTheStartAndNamesTheProperty() {
        new ApplicationContextRunner()
            .withUserConfiguration(Binding.class, RateLimiterConfiguration.class)
            .withPropertyValues("ratelimiter.cleanupIntervalMs=0")
            .run(context -> assertEquals("ratelimiter.cleanup-interval-ms must be at least 1, but is 0",
                NestedExceptionUtils.getMostSpecificCause(context.getStartupFailure()).getMessage()));
    }

    @Test
    void wrongNumbersInThePropertiesAreWarnedAbout(CapturedOutput output) {
        new ApplicationContextRunner()
            .withUserConfiguration(Binding.class, RateLimiterConfiguration.class)
            .withPropertyValues("ratelimiter.refill-rate=0", "ratelimiter.keys.vip.capacity=-1",
                "ratelimiter.patterns.[api*].window-seconds=0", "ratelimiter.keys.fine.capacity=5")
            .run(context -> assertNull(context.getStartupFailure()));
        assertTrue(output.getOut().contains("ratelimiter.refill-rate=0"), output.getOut());
        assertTrue(output.getOut().contains("ratelimiter.keys[vip]"), output.getOut());
        assertTrue(output.getOut().contains("ratelimiter.patterns[api*]"), output.getOut());
        assertFalse(output.getOut().contains("ratelimiter.keys[fine]"));
    }
}
