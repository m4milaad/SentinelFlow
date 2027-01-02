package io.sentinelflow.alerts;

import io.sentinelflow.alerts.AlertSender.AlertException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertSenderTest {

    private final AlertSender sender = new AlertSender(false, JsonMapper.shared());

    @ParameterizedTest
    @ValueSource(strings = {"https://127.0.0.1/x", "https://localhost/x", "https://[::1]/x", "https://10.1.2.3/x",
        "https://192.168.0.1/x", "https://172.16.0.1/x", "https://169.254.169.254/latest/meta-data", "https://0.0.0.0/x",
        "https://[::ffff:10.0.0.1]/x", "http://93.184.216.34/x", "ftp://93.184.216.34/x", "https://me:pw@93.184.216.34/x",
        "https:///x", "not an address"})
    void refusesAddressesBehindTheFirewall(String url) {
        assertThrows(AlertException.class, () -> sender.check(url));
        assertThrows(AlertException.class, () -> sender.send(url, "test", "text"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"100.64.0.1", "192.0.0.8", "198.18.0.1", "240.0.0.1", "224.0.0.1", "fc00::1", "fe80::1",
        "64:ff9b::a00:1", "2002:a00:1::", "2001:0:a00:1::"})
    void knowsTheLessCommonPrivateRanges(String ip) throws Exception {
        assertFalse(AlertSender.isPublic(InetAddress.getByName(ip)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"93.184.216.34", "100.128.0.1", "172.32.0.1", "198.20.0.1", "2606:4700::1111", "2001:4860:4860::8888"})
    void acceptsPublicAddresses(String ip) throws Exception {
        assertTrue(AlertSender.isPublic(InetAddress.getByName(ip)));
    }

    @Test
    void writesWhatEachServiceExpectsAndLetsNobodyBeMentioned() {
        assertEquals(Map.of("text", "&lt;!channel&gt; &amp;"), AlertSender.body("hooks.slack.com", "e", "<!channel> &"));
        assertEquals(Map.of("content", "@everyone", "allowed_mentions", Map.of("parse", List.of())),
            AlertSender.body("Discord.com", "e", "@everyone"));
        Map<String, Object> other = AlertSender.body("notslack.com", "limit-reached", "a < b");
        assertEquals("a < b", other.get("text"));
        assertEquals("limit-reached", other.get("event"));
    }
}
