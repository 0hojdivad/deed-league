package deedleague.support;

import deedleague.DeedLeagueApplication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Base for tests that run the whole application on a random port, against the shared test database
 * and the fake Facebook. Subclasses with the same configuration share one application context.
 */
@SpringBootTest(classes = DeedLeagueApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AppTest {

    public static final String CLIENT_ID = "test-client-id";
    public static final String CLIENT_SECRET = "test-client-secret-Q8vX2";

    protected static final FakeFacebook facebook = FakeFacebook.shared();
    private static final String DATABASE_URL = TestDatabase.newDatabase("app");

    @Autowired
    protected Environment environment;
    @Autowired
    protected JdbcTemplate jdbc;

    /** The properties every application test (and every extra application started by a test) uses. */
    public static Map<String, String> properties() {
        return Map.of(
                "spring.datasource.url", DATABASE_URL,
                "spring.datasource.username", TestDatabase.USER,
                "spring.datasource.password", TestDatabase.PASSWORD,
                "FACEBOOK_CLIENT_ID", CLIENT_ID,
                "FACEBOOK_CLIENT_SECRET", CLIENT_SECRET,
                "deedleague.facebook.dialog-base-url", facebook.baseUrl(),
                "deedleague.facebook.graph-base-url", facebook.baseUrl());
    }

    @DynamicPropertySource
    static void register(DynamicPropertyRegistry registry) {
        properties().forEach((k, v) -> registry.add(k, () -> v));
    }

    protected int port() {
        return Integer.parseInt(environment.getRequiredProperty("local.server.port"));
    }

    protected Browser browser() {
        return new Browser("http://localhost:" + port());
    }

    /** A person with a Facebook ID unique to this call. */
    protected static FakeFacebook.Person newPerson(String name) {
        return new FakeFacebook.Person(String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())), name,
                "https://scontent.example/pic-" + UUID.randomUUID() + ".jpg");
    }

    /** Starts sign-in and returns the {@code state} the application sent to Facebook. */
    protected static String startSignIn(Browser browser) {
        Browser.Response start = browser.get("/oauth2/authorization/facebook");
        assertEquals(302, start.status(), "sign-in did not redirect to Facebook: " + start.body());
        String state = FakeFacebook.form(java.net.URI.create(start.location()).getRawQuery()).get("state");
        assertTrue(state != null && !state.isEmpty(), "no state in " + start.location());
        return state;
    }

    /** Completes a sign-in as {@code person}, as Facebook's redirect back would, and returns that response. */
    protected static Browser.Response signIn(Browser browser, FakeFacebook.Person person) {
        String state = startSignIn(browser);
        return browser.get("/login/oauth2/code/facebook?code=" + facebook.codeFor(person) + "&state=" + state);
    }

    /** Signs in as {@code person} and checks it worked. */
    protected static void signedIn(Browser browser, FakeFacebook.Person person) {
        Browser.Response r = signIn(browser, person);
        assertEquals(302, r.status(), "sign-in callback: " + r.body());
        assertTrue(r.location().endsWith("/") && !r.location().contains("signin=failed"),
                "sign-in did not succeed: redirected to " + r.location());
    }
}
