package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import deedleague.support.JarRunner;
import deedleague.support.TestDatabase;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A development run ({@code ./gradlew bootRun}: the dev source set on the classpath) with a database
 * URL configured, here as a system property rather than {@code SPRING_DATASOURCE_URL}: the
 * development sign-in is not offered.
 */
class DevSignInOffTest {

    // @spec ACCT-DEV-003
    @Test
    void notOfferedWhenADatabaseUrlIsConfigured() throws IOException {
        Path dir = Files.createTempDirectory("deedleague-dev-off");
        int port = JarRunner.freePort();
        FakeFacebook facebook = FakeFacebook.shared();
        try (JarRunner app = JarRunner.startDevelopment(dir,
                Map.of("FACEBOOK_CLIENT_ID", AppTest.CLIENT_ID,
                        "FACEBOOK_CLIENT_SECRET", AppTest.CLIENT_SECRET,
                        "LINK_SECRET", AppTest.LINK_SECRET),
                Map.of("server.port", String.valueOf(port),
                        "spring.datasource.url", TestDatabase.newDatabase("devoff"),
                        "spring.datasource.username", TestDatabase.USER,
                        "spring.datasource.password", TestDatabase.PASSWORD,
                        "deedleague.facebook.dialog-base-url", facebook.baseUrl(),
                        "deedleague.facebook.graph-base-url", facebook.baseUrl()))) {
            app.awaitHttp(port, Duration.ofMinutes(2));
            Browser b = new Browser("http://localhost:" + port);
            assertFalse(Files.exists(dir.resolve(".data")), "the local database was started");
            assertEquals(404, b.get("/dev/sign-in").status());
            assertEquals(404, b.get("/dev/sign-in/remove").status());
            for (String page : List.of("/", "/friends", "/join/AbCdEfGhIjKlMnOpQrSt_-")) {
                Browser.Response r = b.get(page);
                assertEquals(200, r.status(), page);
                assertFalse(r.body().contains("deedleague-dev-sign-in"), page + " carries the development sign-in tag");
            }
        }
    }
}
