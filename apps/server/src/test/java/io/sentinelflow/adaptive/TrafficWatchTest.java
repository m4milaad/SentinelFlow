package io.sentinelflow.adaptive;

import io.sentinelflow.security.abuse.AnomalyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficWatchTest {

    private final List<Object> events = new ArrayList<>();
    private final TrafficWatch watch = new TrafficWatch(events::add);
    private long second = 1;

    private void traffic(int seconds, int... tokens) {
        for (int i = 0; i < seconds; i++) {
            watch.record("k", tokens[i % tokens.length], second++);
        }
    }

    @Test
    void reportsASuddenRiseOnceAndNeverEvenTraffic() {
        traffic(300, 2, 3, 2);
        assertEquals(List.of(), events);

        // The rate matters, not the size of one request
        for (int i = 0; i < 100; i++) {
            watch.record("k", 1, second);
        }
        second++;
        traffic(3, 2);

        assertEquals(1, events.size());
        AnomalyEvent event = (AnomalyEvent) events.getFirst();
        assertEquals("k", event.key());
        assertEquals("CRITICAL", event.change().severity());
        assertEquals(2.3, event.change().usual(), 0.1);
    }

    @Test
    void knowsTheMeanAndDeviationOfWhatItSaw() {
        traffic(511, 10, 30); // 500 learned, 10 latest, 1 still counting
        TrafficChange even = watch.changeOf("k");
        assertEquals(20, even.usual(), 0.001);
        assertEquals(20, even.now(), 0.001);
        traffic(11, 50);
        assertEquals((50 - 20) / 10.0, watch.changeOf("k").score(), 0.1);
    }

    @Test
    void judgesNothingBeforeItKnowsEnough() {
        traffic(TrafficWatch.ENOUGH + TrafficWatch.LATEST, 1); // the last one is still counting
        traffic(5, 1000);
        assertEquals(TrafficWatch.ENOUGH, watch.secondsLearned("k"), "starts to judge here");
        events.clear();

        TrafficWatch young = new TrafficWatch(events::add);
        for (int i = 1; i < TrafficWatch.ENOUGH; i++) {
            young.record("k", i < 50 ? 1 : 1000, i);
        }
        assertEquals(List.of(), events);
        assertEquals(0, young.changeOf("k").score());
    }

    @Test
    void anAttackIsNotLearnedAsUsual() {
        traffic(300, 2);
        for (int i = 0; i < 20; i++) {
            traffic(1, 500);
        }
        assertTrue(events.size() > 5, "still reported: " + events.size());
        assertEquals(2, watch.changeOf("k").usual(), 0.5);
    }

    @Test
    void aFailingListenerDoesNotFailTheCheck() {
        TrafficWatch failing = new TrafficWatch(event -> {
            throw new IllegalStateException("test");
        });
        assertDoesNotThrow(() -> {
            for (int i = 1; i < 300; i++) {
                failing.record("k", i < 250 ? 1 : 1000, i);
            }
        });
    }

    @Test
    void forgetsKeysThatAreNotUsedForAnHour() {
        watch.record("old", 1, 1000);
        watch.record("new", 1, 4000);
        watch.forgetIdleKeys(4700);
        assertEquals(Set.of("new"), watch.keys());
        assertEquals(0, watch.secondsLearned("old"));
        assertEquals(new TrafficChange(0, 0, 0), watch.changeOf("old"));
    }

    @ParameterizedTest
    @CsvSource({"-9, NONE, NONE", "2.9, NONE, NONE", "3, LOW, SUSTAINED_HIGH", "4, MEDIUM, SUSTAINED_HIGH",
        "5.5, HIGH, SPIKE", "6, CRITICAL, SPIKE"})
    void namesTheSizeOfAChange(double score, String severity, String type) {
        TrafficChange change = new TrafficChange(1, 1, score);
        assertEquals(severity, change.severity());
        assertEquals(type, change.type());
    }
}
