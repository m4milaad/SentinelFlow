package io.sentinelflow.ratelimit;

import io.sentinelflow.ratelimit.CompositeRateLimitConfig.LimitDefinition;
import io.sentinelflow.ratelimit.api.CompositeRateLimitResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Every request here asks for 2 tokens: a limit of 5 has room for that, a limit of 1 never has. */
class CompositeRateLimiterServiceTest {

    private final RateLimiterService rateLimiterService = mock(RateLimiterService.class);
    private final InMemoryRateLimiterBackend localBackend = new InMemoryRateLimiterBackend();
    private final CompositeRateLimiterService service =
        new CompositeRateLimiterService(rateLimiterService, localBackend);

    @AfterEach
    void tearDown() {
        localBackend.shutdown();
    }

    private static LimitDefinition limit(String name, boolean room, double weight) {
        return new LimitDefinition(name, RateLimitAlgorithm.FIXED_WINDOW, null, room ? 5 : 1, 1, weight, 0, null);
    }

    private CompositeRateLimitResponse check(String key, CombinationLogic logic, Map<String, Double> weights,
                                             LimitDefinition... limits) {
        return service.checkCompositeRateLimit(key, 2,
            new CompositeRateLimitConfig(Arrays.asList(limits), logic, weights, false));
    }

    @ParameterizedTest(name = "{0} with room {1}")
    @CsvSource(nullValues = "-", textBlock = """
        ALL_MUST_PASS,    yyy, true,  -, 1
        ALL_MUST_PASS,    yny, false, b, 0
        ALL_MUST_PASS,    nyy, false, a, 0
        ALL_MUST_PASS,    ynn, false, b, 0
        ALL_MUST_PASS,    nnn, false, a, 0
        HIERARCHICAL_AND, yyy, true,  -, 1
        HIERARCHICAL_AND, yny, false, b, 0
        HIERARCHICAL_AND, nyy, false, a, 0
        HIERARCHICAL_AND, ynn, false, b, 0
        HIERARCHICAL_AND, nnn, false, a, 0
        PRIORITY_BASED,   yyy, true,  -, 1
        PRIORITY_BASED,   yny, false, b, 0
        PRIORITY_BASED,   nyy, false, a, 0
        PRIORITY_BASED,   ynn, false, b, 0
        PRIORITY_BASED,   nnn, false, a, 0
        ANY_CAN_PASS,     yyy, true,  -, 1
        ANY_CAN_PASS,     yny, true,  -, 1
        ANY_CAN_PASS,     nyy, true,  -, 1
        ANY_CAN_PASS,     ynn, true,  -, 1
        ANY_CAN_PASS,     nnn, false, a, 0
        WEIGHTED_AVERAGE, yyy, true,  -, 1
        WEIGHTED_AVERAGE, yny, true,  -, 0.6666666666666666
        WEIGHTED_AVERAGE, nyy, true,  -, 0.6666666666666666
        WEIGHTED_AVERAGE, ynn, false, b, 0.3333333333333333
        WEIGHTED_AVERAGE, nnn, false, a, 0
        """)
    void theLogicDecidesWhichLimitsNeedRoom(CombinationLogic logic, String room, boolean allowed, String limiting,
                                            double score) {
        CompositeRateLimitResponse response = check("key", logic, null, limit("a", room.charAt(0) == 'y', 1),
            limit("b", room.charAt(1) == 'y', 1), limit("c", room.charAt(2) == 'y', 1));

        assertEquals(allowed, response.isAllowed());
        assertEquals(limiting, response.getLimitingComponent());
        assertEquals(logic, response.getCombinationResult().logic());
        assertEquals(score, response.getCombinationResult().overallScore());
        assertEquals(List.of("a", "b", "c"), List.copyOf(response.getComponentResults().keySet()));
        int i = 0;
        for (String name : response.getComponentResults().keySet()) {
            boolean hasRoom = room.charAt(i++) == 'y';
            assertEquals(hasRoom, response.getComponentResults().get(name).allowed());
            assertEquals(hasRoom ? 1.0 : 0.0, response.getCombinationResult().componentScores().get(name));
        }
    }

    @Test
    void theScoreNeverContradictsTheDecision() {
        Random random = new Random(42);
        for (int run = 0; run < 2000; run++) {
            CombinationLogic logic = CombinationLogic.values()[random.nextInt(CombinationLogic.values().length)];
            List<LimitDefinition> limits = new ArrayList<>();
            Map<String, Double> weights = new HashMap<>();
            double total = 0;
            double passing = 0;
            String firstFull = null;
            int count = 1 + random.nextInt(5);
            for (int i = 0; i < count; i++) {
                String name = "l" + i;
                boolean room = random.nextBoolean();
                int own = 1 + random.nextInt(4);
                limits.add(limit(name, room, own));
                int given = random.nextInt(8) - 3; // 0 and below count as not given
                if (random.nextBoolean()) {
                    weights.put(name, (double) given);
                }
                double weight = weights.getOrDefault(name, 0.0) > 0 ? given : own;
                total += weight;
                passing += room ? weight : 0;
                firstFull = firstFull == null && !room ? name : firstFull;
            }
            CompositeRateLimitResponse response =
                check("run" + run, logic, weights, limits.toArray(LimitDefinition[]::new));

            double score = response.getCombinationResult().overallScore();
            String context = logic + " " + limits + " " + weights;
            if (logic == CombinationLogic.WEIGHTED_AVERAGE) {
                assertEquals(passing / total, score, context);
                assertEquals(score >= 0.5, response.isAllowed(), context);
            } else {
                assertEquals(response.isAllowed() ? 1.0 : 0.0, score, context);
            }
            assertEquals(response.isAllowed() ? null : firstFull, response.getLimitingComponent(), context);
        }
    }

    @Test
    void aWeightInTheRequestDecidesAndScores() {
        LimitDefinition roomy = limit("a", true, 1);
        LimitDefinition full = limit("b", false, 3);

        CompositeRateLimitResponse own = check("1", CombinationLogic.WEIGHTED_AVERAGE, null, roomy, full);
        assertFalse(own.isAllowed());
        assertEquals(0.25, own.getCombinationResult().overallScore());

        CompositeRateLimitResponse given =
            check("2", CombinationLogic.WEIGHTED_AVERAGE, Map.of("a", 9.0, "nobody", 100.0), roomy, full);
        assertTrue(given.isAllowed());
        assertEquals(0.75, given.getCombinationResult().overallScore());

        Map<String, Double> unusable = new HashMap<>();
        unusable.put("a", null);
        unusable.put("b", 0.0);
        assertEquals(0.25, check("3", CombinationLogic.WEIGHTED_AVERAGE, unusable, roomy, full)
            .getCombinationResult().overallScore());
    }

    @Test
    void limitsWithTheSameKeyAreSharedAndARefusalChargesNothing() {
        LimitDefinition own = new LimitDefinition("own", RateLimitAlgorithm.FIXED_WINDOW, "USER", 10, 1, 1.0, 0, null);
        LimitDefinition company = new LimitDefinition("company", RateLimitAlgorithm.FIXED_WINDOW, "TENANT", 3, 1,
            1.0, 0, null, "org:acme");

        assertTrue(check("ann", CombinationLogic.ALL_MUST_PASS, null, own, company).isAllowed());
        CompositeRateLimitResponse bob = check("bob", CombinationLogic.ALL_MUST_PASS, null, own, company);

        assertFalse(bob.isAllowed());
        assertEquals("company", bob.getLimitingComponent());
        assertEquals(new CompositeRateLimitResponse.ComponentResult(false, 1, 3, "TENANT"),
            bob.getComponentResults().get("company"));
        assertEquals(new CompositeRateLimitResponse.ComponentResult(true, 10, 10, "USER"),
            bob.getComponentResults().get("own"));
    }

    static Stream<Arguments> unusableLimits() {
        String name = "Every limit in compositeConfig needs its own name";
        String numbers = "Capacity, refill rate and window must be at least 1: a";
        RateLimitAlgorithm bucket = RateLimitAlgorithm.TOKEN_BUCKET;
        LimitDefinition good = new LimitDefinition("a", bucket, 1, 1);
        return Stream.of(
            Arguments.of(null, "compositeConfig needs at least one limit"),
            Arguments.of(List.of(), "compositeConfig needs at least one limit"),
            Arguments.of(Arrays.asList(good, null), name),
            Arguments.of(List.of(new LimitDefinition(null, bucket, 1, 1)), name),
            Arguments.of(List.of(new LimitDefinition(" ", bucket, 1, 1)), name),
            Arguments.of(List.of(good, good), name),
            Arguments.of(List.of(new LimitDefinition("a", bucket, 0, 1)), numbers),
            Arguments.of(List.of(new LimitDefinition("a", bucket, 1, 0)), numbers),
            Arguments.of(List.of(new LimitDefinition("a", RateLimitAlgorithm.FIXED_WINDOW, null, 1, 1, 1.0, 0, null,
                null, 0)), numbers),
            Arguments.of(List.of(new LimitDefinition("a", RateLimitAlgorithm.COMPOSITE, 1, 1)),
                "A composite limit cannot contain another composite"));
    }

    @ParameterizedTest
    @MethodSource("unusableLimits")
    void limitsThatCannotBeCheckedAreRefused(List<LimitDefinition> limits, String message) {
        CompositeRateLimitConfig config = new CompositeRateLimitConfig(limits, CombinationLogic.ALL_MUST_PASS);

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
            () -> service.checkCompositeRateLimit("key", 1, config));

        assertEquals(message, refused.getMessage());
    }

    @Test
    void theConfigurationDoesNotChangeWithTheCallersListAndMap() {
        List<LimitDefinition> limits = new ArrayList<>(Arrays.asList(limit("a", true, 1), null));
        Map<String, Double> weights = new HashMap<>(Map.of("a", 2.0));
        CompositeRateLimitConfig config = new CompositeRateLimitConfig(limits, null, weights, false);

        limits.clear();
        weights.clear();

        assertEquals(2, config.getLimits().size());
        assertEquals(Map.of("a", 2.0), config.getWeights());
        assertEquals(CombinationLogic.ALL_MUST_PASS, config.getCombinationLogic());
        assertThrows(UnsupportedOperationException.class, () -> config.getLimits().clear());
        assertThrows(UnsupportedOperationException.class, () -> config.getWeights().clear());
    }

    @Test
    void withoutACompositeConfigTheUsualLimitAnswers() {
        when(rateLimiterService.check("key", 1)).thenReturn(new LimitResult(true, 10, 9, 0, 500));
        when(rateLimiterService.check("full", 1)).thenReturn(new LimitResult(false, 10, 0, 500, 5000));

        CompositeRateLimitResponse allowed = service.checkCompositeRateLimit("key", 1, null);
        CompositeRateLimitResponse refused = service.checkCompositeRateLimit("full", 1, null);

        assertTrue(allowed.isAllowed());
        assertEquals("key", allowed.getKey());
        assertEquals(1, allowed.getTokensRequested());
        assertNull(allowed.getLimitingComponent());
        assertEquals(1.0, allowed.getCombinationResult().overallScore());
        assertFalse(refused.isAllowed());
        assertEquals("default", refused.getLimitingComponent());
        assertEquals(0.0, refused.getCombinationResult().overallScore());
        verify(rateLimiterService).check("key", 1);
    }

    @Test
    void removingAKeyResetsItsLimitsAndNoOtherKeys() {
        RateLimiterService keys = new RateLimiterService();
        keys.setLocalBackend(localBackend);
        LimitDefinition once = new LimitDefinition("b:c", RateLimitAlgorithm.FIXED_WINDOW, 3, 1);
        for (String key : List.of("a", "a:b")) {
            assertTrue(check(key, CombinationLogic.ALL_MUST_PASS, null, once).isAllowed());
            assertFalse(check(key, CombinationLogic.ALL_MUST_PASS, null, once).isAllowed());
        }

        assertTrue(keys.removeKey("a"));
        assertFalse(keys.removeKey("a"));
        assertFalse(check("a:b", CombinationLogic.ALL_MUST_PASS, null, once).isAllowed());
        assertTrue(check("a", CombinationLogic.ALL_MUST_PASS, null, once).isAllowed());
        keys.shutdown();
    }
}
