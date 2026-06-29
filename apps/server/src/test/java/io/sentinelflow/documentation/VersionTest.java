package io.sentinelflow.documentation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A release has one version, which stands in many files. See releasing.md. */
class VersionTest {

    static final String VERSION = first("apps/server/pom.xml", "</parent>.*?<version>(.+?)</version>");

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        clients/java/pom.xml                    | <version>(.+?)</version>
        clients/node/package.json               | "version": "(.+?)"
        clients/python/pyproject.toml           | version = "(.+?)"
        deploy/kubernetes/base/deployment.yaml                | app.kubernetes.io/version: "(.+?)"
        deploy/kubernetes/environments/prod/kustomization.yaml| newTag: (\\S+)
        """)
    void isTheSameInAllProjectFiles(String file, String pattern) {
        assertEquals(VERSION, first(file, pattern));
    }

    @ParameterizedTest
    @CsvSource({"README.md", "deploy/kubernetes/README.md", "clients/README.md"})
    void isTheSameInAllExamples(String file) {
        Matcher versions = Pattern.compile(
            "(?:releases/download/v|IMAGE_TAG=|sentinelflow:|sentinelflow-|starter-)(\\d+\\.\\d+\\.\\d+)").matcher(read(file));
        assertTrue(versions.find(), "No version in " + file);
        do {
            assertEquals(VERSION, versions.group(1), versions.group());
        } while (versions.find());
    }

    private static String first(String file, String pattern) {
        Matcher matcher = Pattern.compile(pattern, Pattern.DOTALL).matcher(read(file));
        assertTrue(matcher.find(), pattern + " is not in " + file);
        return matcher.group(1);
    }

    private static String read(String file) {
        try {
            return Files.readString(Path.of("../..", file));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
