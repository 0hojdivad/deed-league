package deedleague.accounts;

import deedleague.support.JarRunner;
import deedleague.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Start-up without the Facebook settings, from the built jar. */
class FacebookSettingsTest {

    @TempDir
    Path cwd;

    // @spec ACCT-SIGNIN-008
    @Test
    void failsAtStartWithoutFacebookSettings() {
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment(TestDatabase.newDatabase("fb")));
        env.remove("FACEBOOK_CLIENT_ID");
        env.put("FACEBOOK_CLIENT_SECRET", "");
        try (JarRunner app = JarRunner.start(cwd, env)) {
            assertNotEquals(0, app.awaitExit(Duration.ofSeconds(90)), "application started without Facebook settings");
            String out = app.output();
            assertTrue(out.contains("FACEBOOK_CLIENT_ID") && out.contains("FACEBOOK_CLIENT_SECRET"),
                    "failure does not name both missing variables:\n" + out);
        }
    }
}
