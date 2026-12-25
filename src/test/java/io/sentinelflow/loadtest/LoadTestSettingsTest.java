package io.sentinelflow.loadtest;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LoadTestSettingsTest {

    private static LoadTestSettings withHeaders(Map<String, String> headers) {
        return new LoadTestSettings("load", 10, 5, 2, 1, LoadTestSettings.Pattern.STEADY, 1000, null, headers);
    }

    @Test
    void laterChangesToTheHeadersDoNotReachTheTest() {
        Map<String, String> headers = new HashMap<>(Map.of("X-Test", "1"));
        LoadTestSettings settings = withHeaders(headers);
        headers.clear();

        assertEquals(Map.of("X-Test", "1"), settings.headers());
        assertNull(withHeaders(null).headers());
    }
}
