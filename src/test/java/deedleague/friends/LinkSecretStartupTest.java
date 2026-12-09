package deedleague.friends;

import deedleague.support.JarRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The built jar will not start without a usable LINK_SECRET. */
class LinkSecretStartupTest {

    private static final Duration START = Duration.ofSeconds(90);

    @TempDir
    Path cwd;

    private void assertStopsNamingLinkSecret(String value) {
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment("jdbc:postgresql://localhost:1/unused"));
        if (value == null) {
            env.remove("LINK_SECRET");
        } else {
            env.put("LINK_SECRET", value);
        }
        try (JarRunner app = JarRunner.start(cwd, env)) {
            assertNotEquals(0, app.awaitExit(START), "application started with LINK_SECRET=" + value);
            assertTrue(app.output().contains("LINK_SECRET"), "failure does not name LINK_SECRET:\n" + app.output());
        }
    }

    // @spec FRND-LINK-006
    @Test
    void missingSecretStopsStartUp() {
        assertStopsNamingLinkSecret(null);
    }

    // @spec FRND-LINK-006
    @Test
    void shortSecretStopsStartUp() {
        assertStopsNamingLinkSecret("only-31-characters-long-secret!");
    }
}
