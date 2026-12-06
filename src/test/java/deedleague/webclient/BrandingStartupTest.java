package deedleague.webclient;

import deedleague.support.JarRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An invalid branding setting stops the built jar at start-up. */
class BrandingStartupTest {

    private static final Duration START = Duration.ofSeconds(90);

    @TempDir
    Path cwd;

    private void assertStopsNaming(String variable, String value) {
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment("jdbc:postgresql://localhost:1/unused"));
        env.put(variable, value);
        try (JarRunner app = JarRunner.start(cwd, env)) {
            assertNotEquals(0, app.awaitExit(START), "application started with " + variable + "=" + value);
            assertTrue(app.output().contains(variable), "failure does not name " + variable + ":\n" + app.output());
        }
    }

    // @spec WEB-BRAND-003
    @Test
    void invalidColourStopsStartUp() {
        assertStopsNaming("BRAND_COLOUR_ACCENT", "blue");
    }

    // @spec WEB-BRAND-004
    @Test
    void invalidLogoStopsStartUp() {
        assertStopsNaming("BRAND_LOGO_URL", "//evil.example/logo.png");
    }
}
