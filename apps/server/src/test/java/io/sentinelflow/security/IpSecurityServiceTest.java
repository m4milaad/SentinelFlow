package io.sentinelflow.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IpSecurityServiceTest {

    private final SecurityConfiguration configuration = new SecurityConfiguration();
    private final IpSecurityService service = new IpSecurityService(configuration);

    private static List<String> entries(String spaceSeparated) {
        return spaceSeparated == null ? List.of() : List.of(spaceSeparated.split(" "));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
        # whitelist                          | blacklist                  | address                  | allowed
        -                                    | -                          | 192.168.1.1              | true
        -                                    | -                          | not-an-ip                | true
        -                                    | 192.168.1.100 10.0.0.50    | 10.0.0.50                | false
        -                                    | 192.168.1.100              | 192.168.1.1              | true
        127.0.0.1 192.168.1.10               | -                          | 192.168.1.10             | true
        127.0.0.1 192.168.1.10               | -                          | 10.0.0.1                 | false
        127.0.0.1 192.168.1.10               | 127.0.0.1                  | 127.0.0.1                | false
        10.0.0.1                             | -                          | 010.000.0.01             | true
        ::1                                  | -                          | 0:0:0:0:0:0:0:1          | true
        ::1                                  | -                          | ::2                      | false
        127.0.0.1                            | -                          | ::ffff:127.0.0.1         | true
        -                                    | 127.0.0.1                  | 0:0:0:0:0:ffff:7f00:1    | false
        ::ffff:10.1.2.3                      | -                          | 10.1.2.3                 | true
        -                                    | 10.1.2.3                   | ::FFFF:10.1.2.3          | false
        -                                    | 10.0.0.0/8                 | 0:0:0:0:0:ffff:10.1.2.3  | false
        -                                    | ::FFFF:10.1.2.3            | 10.1.2.3                 | false
        ::1                                  | -                          | 1:::1                    | false
        2001:0db8:0000:0000:0000:8a2e:0370:7334 | -                       | 2001:DB8::8a2e:370:7334  | true
        fe80:0:0:0:0:0:0:1                   | -                          | fe80::1                  | true
        0:0:0:0:0:0:0:0                      | -                          | ::                       | true
        0:0:0:0:1:0:0:0                      | -                          | 0:0:0:0:1::              | true
        0.0.0.1                              | -                          | ::0.0.0.1                | false
        192.168.1.0/24 2001:db8::/32         | 192.168.1.64/26            | 192.168.1.7              | true
        192.168.1.0/24 2001:db8::/32         | 192.168.1.64/26            | ::ffff:192.168.1.7       | true
        192.168.1.0/24 2001:db8::/32         | 192.168.1.64/26            | 2001:db8:1::1            | true
        192.168.1.0/24 2001:db8::/32         | 192.168.1.64/26            | 192.168.1.70             | false
        192.168.1.0/24 2001:db8::/32         | 192.168.1.64/26            | 192.168.2.7              | false
        192.168.1.0/24 2001:db8::/32         | -                          | not-an-ip                | false
        0.0.0.0/0                            | -                          | 203.0.113.9              | true
        0.0.0.0/0                            | -                          | 2001:db8::1              | false
        10.1.2.3/8                           | -                          | 10.200.0.1               | true
        not-an-ip                            | -                          | not-an-ip                | true
        not-an-ip                            | -                          | still-not-an-ip          | false
        127.0.0.1                            | -                          | localhost                | false
        fe80::1                              | -                          | fe80::1%1                | false
        ::1                                  | -                          | [::1]                    | false
        -                                    | 10.0.0.0/8                 | 10.0.0.0/8               | false
        """)
    void theListsDecideWhoGetsIn(String whitelist, String blacklist, String address, boolean allowed) {
        configuration.getIp().setWhitelist(entries(whitelist));
        configuration.getIp().setBlacklist(entries(blacklist));

        assertEquals(allowed, service.isIpAllowed(address));
    }

    @Test
    void aMissingOrBlankAddressIsRefused() {
        assertFalse(service.isIpAllowed(null));
        assertFalse(service.isIpAllowed(""));
        assertFalse(service.isIpAllowed("   "));
    }

    @Test
    void aWrongRangeStopsTheStartAndSaysWhy() {
        configuration.getIp().setBlacklist(List.of("192.168.1.0/99"));

        var failure = assertThrows(IllegalArgumentException.class, service::checkRanges);

        assertEquals("IP address 192.168.1.0 is too short for bitmask of length 99", failure.getMessage());
    }

    @Test
    void aListThatChangesIsReadAgain() {
        assertTrue(service.isIpAllowed("10.0.0.1"));

        configuration.getIp().setBlacklist(List.of("10.0.0.0/8"));
        assertFalse(service.isIpAllowed("10.0.0.1"));

        configuration.getIp().setBlacklist(List.of());
        configuration.getIp().setWhitelist(List.of("192.0.2.1"));
        assertFalse(service.isIpAllowed("10.0.0.1"));

        SecurityConfiguration.Ip replaced = new SecurityConfiguration.Ip();
        replaced.setWhitelist(List.of("10.0.0.1"));
        configuration.setIp(replaced);
        assertTrue(service.isIpAllowed("10.0.0.1"));
    }

    @Test
    void aWrongRangeThatArrivesLaterLetsNobodyIn() {
        assertTrue(service.isIpAllowed("10.0.0.1"));

        configuration.getIp().setBlacklist(List.of("10.0.0.0/99"));

        assertThrows(IllegalArgumentException.class, () -> service.isIpAllowed("10.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> service.isIpAllowed("192.0.2.1"));
    }

    @Test
    void theListsCannotBeChangedBehindTheServicesBack() {
        List<String> mine = new ArrayList<>(List.of("10.0.0.1"));
        configuration.getIp().setBlacklist(mine);

        mine.clear();

        assertFalse(service.isIpAllowed("10.0.0.1"));
        assertThrows(UnsupportedOperationException.class, () -> configuration.getIp().getBlacklist().clear());
    }

    @Test
    void propertiesAreBoundOverListsThatAreAlreadySet() {
        configuration.getIp().setBlacklist(List.of("192.0.2.1"));
        var source = new MapConfigurationPropertySource(Map.of(
            "ratelimiter.security.ip.blacklist[0]", "10.0.0.0/8",
            "ratelimiter.security.ip.whitelist", "192.0.2.1,10.0.0.1",
            "ratelimiter.security.api-keys.valid-keys[0]", "k"));

        new Binder(source).bind("ratelimiter.security", Bindable.ofInstance(configuration));

        assertEquals(List.of("10.0.0.0/8"), configuration.getIp().getBlacklist());
        assertEquals(List.of("192.0.2.1", "10.0.0.1"), configuration.getIp().getWhitelist());
        assertEquals(List.of("k"), configuration.getApiKeys().getValidKeys());
        assertFalse(service.isIpAllowed("10.0.0.1"));
        assertTrue(service.isIpAllowed("192.0.2.1"));
    }

    /** The model: an entry covers an address of its own kind when the leading {@code bits} bits are equal. */
    private static boolean covers(List<byte[]> addresses, List<Integer> bits, byte[] address) {
        for (int i = 0; i < addresses.size(); i++) {
            byte[] entry = addresses.get(i);
            if (entry.length == address.length && new BigInteger(1, entry).xor(new BigInteger(1, address))
                    .shiftRight(entry.length * 8 - bits.get(i)).signum() == 0) {
                return true;
            }
        }
        return false;
    }

    private static byte[] randomAddress(Random random) {
        byte[] address = new byte[random.nextBoolean() ? 4 : 16];
        // few distinct bits, so that entries and addresses often meet
        for (int i = 0; i < 3; i++) {
            address[random.nextInt(address.length)] |= (byte) (1 << random.nextInt(8));
        }
        return address;
    }

    private static String write(Random random, byte[] address) throws UnknownHostException {
        String usual = InetAddress.getByAddress(address).getHostAddress();
        return address.length == 4 && random.nextBoolean() ? "::ffff:" + usual : usual;
    }

    @Test
    void randomListsAgreeWithASimpleModel() throws UnknownHostException {
        Random random = new Random(42);
        int refused = 0;
        for (int round = 0; round < 500; round++) {
            List<List<String>> texts = List.of(new ArrayList<>(), new ArrayList<>());
            List<List<byte[]>> addresses = List.of(new ArrayList<>(), new ArrayList<>());
            List<List<Integer>> bits = List.of(new ArrayList<>(), new ArrayList<>());
            for (int list = 0; list < 2; list++) {
                for (int i = random.nextInt(4); i > 0; i--) {
                    byte[] address = randomAddress(random);
                    boolean range = random.nextBoolean();
                    int length = range ? random.nextInt(address.length * 8 + 1) : address.length * 8;
                    String text = InetAddress.getByAddress(address).getHostAddress();
                    texts.get(list).add(range ? text + "/" + length : text);
                    addresses.get(list).add(address);
                    bits.get(list).add(length);
                }
            }
            configuration.getIp().setBlacklist(texts.get(0));
            configuration.getIp().setWhitelist(texts.get(1));
            for (int i = 0; i < 40; i++) {
                byte[] address = randomAddress(random);
                String written = write(random, address);
                boolean expected = !covers(addresses.get(0), bits.get(0), address)
                    && (texts.get(1).isEmpty() || covers(addresses.get(1), bits.get(1), address));

                assertEquals(expected, service.isIpAllowed(written), () -> written + " in " + texts);
                refused += expected ? 0 : 1;
            }
        }
        assertTrue(refused > 1000 && refused < 19_000, "the model must see both answers: " + refused);
    }

    @Test
    void checksStayRightWhileTheListsChange() throws Exception {
        configuration.getIp().setWhitelist(List.of("10.0.0.0/8"));
        configuration.getIp().setBlacklist(List.of("10.6.6.6"));
        AtomicBoolean done = new AtomicBoolean();
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> readers = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                readers.add(pool.submit(() -> {
                    while (!done.get()) {
                        assertTrue(service.isIpAllowed("10.0.0.1"));
                        assertFalse(service.isIpAllowed("10.6.6.6"));
                        assertFalse(service.isIpAllowed("192.0.2.1"));
                    }
                }));
            }
            for (int i = 0; i < 2000; i++) {
                configuration.getIp().setWhitelist(List.of("10.0.0.0/8", "172.16.0." + i % 250));
                configuration.getIp().setBlacklist(List.of("10.6.6.6", "198.51.100." + i % 250));
            }
            done.set(true);
            for (Future<?> reader : readers) {
                reader.get();
            }
        }
    }
}
