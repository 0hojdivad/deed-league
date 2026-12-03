package deedleague.platform;

import deedleague.support.JarRunner;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks of the jar that `./gradlew build` produces. */
class JarTest {

    // @spec PLAT-BUILD-001
    @Test
    void buildProducesExactlyOneExecutableJar() throws IOException {
        Path jar = JarRunner.jar();
        List<Path> jars;
        try (Stream<Path> files = Files.list(jar.getParent())) {
            jars = files.filter(p -> p.toString().endsWith(".jar")).toList();
        }
        assertEquals(List.of(jar), jars, "build/libs must hold exactly the executable jar");
        try (JarFile jf = new JarFile(jar.toFile())) {
            assertEquals("deedleague.DeedLeagueApplication", jf.getManifest().getMainAttributes().getValue("Start-Class"));
            assertTrue(jf.getManifest().getMainAttributes().getValue("Main-Class").startsWith("org.springframework.boot.loader"),
                    "not an executable Spring Boot jar");
        }
    }

    // @spec PLAT-BUILD-002
    @Test
    void jarContainsNoEmbeddedPostgres() throws IOException {
        try (JarFile jf = new JarFile(JarRunner.jar().toFile())) {
            List<String> offending = jf.stream().map(e -> e.getName())
                    .filter(n -> n.contains("embedded-postgres") || n.contains("io/zonky") || n.endsWith(".txz")
                            || n.contains("deedleague/dev/"))
                    .toList();
            assertTrue(offending.isEmpty(), "jar contains embedded PostgreSQL: " + offending);
        }
    }
}
