package io.sentinelflow.documentation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every link in the docs goes somewhere, also the ones in the alert rules. */
class DocumentationTest {

    private static final Path REPOSITORY = Path.of("../..").toAbsolutePath().normalize();
    private static final Pattern LINK = Pattern.compile("]\\(([^)\\s]+)\\)|(?:src|srcset)=\"([^\"]+)\"");
    private static final Pattern RUNBOOK = Pattern.compile("blob/main/([^\"#]+)(#[^\"]+)?");
    private static final Pattern CODE_BLOCK = Pattern.compile("(?ms)^ *```.*?^ *```");

    @Test
    void linksLeadSomewhere() {
        List<String> broken = new ArrayList<>();
        List<Path> pages = pages();
        assertTrue(pages.size() > 20, "Found only " + pages);
        for (Path page : pages) {
            LINK.matcher(CODE_BLOCK.matcher(read(page)).replaceAll("")).results()
                .map(link -> link.group(1) != null ? link.group(1) : link.group(2))
                .filter(link -> !link.matches("(https?|mailto):.*"))
                .filter(link -> !leadsSomewhere(page, link))
                .forEach(link -> broken.add(REPOSITORY.relativize(page) + ": " + link));
        }
        assertEquals(List.of(), broken);
    }

    @Test
    void alertsLinkToTheRunbook() {
        List<MatchResult> links = RUNBOOK.matcher(
            read(REPOSITORY.resolve("deploy/kubernetes/monitoring/prometheus/rules.yaml"))).results().toList();
        assertTrue(links.size() > 5);
        for (MatchResult link : links) {
            String target = link.group(1) + (link.group(2) == null ? "" : link.group(2));
            assertTrue(leadsSomewhere(REPOSITORY.resolve("README.md"), target), target);
        }
    }

    private static boolean leadsSomewhere(Path page, String link) {
        String[] parts = link.split("#", 2);
        Path target = parts[0].isEmpty() ? page : page.resolveSibling(parts[0]).normalize();
        return Files.exists(target) && (parts.length == 1 || headings(target).contains(parts[1]));
    }

    /** The anchors that GitHub makes from the headings. */
    private static List<String> headings(Path page) {
        return CODE_BLOCK.matcher(read(page)).replaceAll("").lines().filter(line -> line.matches("#{1,6} .*"))
            .map(line -> line.replaceFirst("#+ ", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N} _-]", "").strip().replace(' ', '-'))
            .toList();
    }

    private static List<Path> pages() {
        try (Stream<Path> files = Files.walk(REPOSITORY)) {
            return files.filter(file -> file.toString().endsWith(".md"))
                .filter(file -> !file.toString().matches(".*[/\\\\](node_modules|target|dist|logo-concepts)[/\\\\].*"))
                .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
