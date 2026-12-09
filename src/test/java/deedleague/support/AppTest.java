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
    public static final String LINK_SECRET = "test-link-secret-0123456789abcdefghijklmnop";

    protected static final FakeFacebook facebook = FakeFacebook.shared();
    private static final String DATABASE_URL = TestDatabase.newDatabase("app");

    @Autowired
    protected Environment environment;
    @Autowired
    protected JdbcTemplate jdbc;

    /** A signed-in person, with an HTTP client holding their session and CSRF cookies. */
    public record Member(long id, String name, FakeFacebook.Person facebook, Browser http) {
    }

    /** The properties every application test (and every extra application started by a test) uses. */
    public static Map<String, String> properties() {
        return Map.ofEntries(
                Map.entry("spring.datasource.url", DATABASE_URL),
                Map.entry("spring.datasource.username", TestDatabase.USER),
                Map.entry("spring.datasource.password", TestDatabase.PASSWORD),
                Map.entry("FACEBOOK_CLIENT_ID", CLIENT_ID),
                Map.entry("FACEBOOK_CLIENT_SECRET", CLIENT_SECRET),
                Map.entry("LINK_SECRET", LINK_SECRET),
                // Expired deed invitations are noticed every second in tests (production: well within a minute).
                Map.entry("deedleague.invitations.expiry-check", "PT1S"),
                Map.entry("deedleague.facebook.dialog-base-url", facebook.baseUrl()),
                Map.entry("deedleague.facebook.graph-base-url", facebook.baseUrl()));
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

    /** Signs up and signs in a new person, ready to call the API (CSRF cookie held). */
    protected Member member(String name) {
        Browser b = browser();
        FakeFacebook.Person p = newPerson(name);
        signedIn(b, p);
        Browser.Response me = b.get("/api/me");
        assertEquals(200, me.status(), "new member cannot reach /api/me");
        return new Member(Json.id(Json.object(me.body()).get("id")), name, p, b);
    }

    /** The member's personal invite link, from {@code GET /api/invite-link}. */
    protected static String inviteLink(Member m) {
        Browser.Response r = m.http().get("/api/invite-link");
        assertEquals(200, r.status(), "GET /api/invite-link: " + r.body());
        return (String) Json.object(r.body()).get("url");
    }

    /** The token at the end of an invite link. */
    protected static String token(String link) {
        return link.substring(link.lastIndexOf('/') + 1);
    }

    /** Makes {@code a} and {@code b} friends: {@code b} accepts {@code a}'s personal link. */
    protected static void befriend(Member a, Member b) {
        Browser.Response r = b.http().sendWithCsrf("POST", "/api/invitations/" + token(inviteLink(a)) + "/accept", null);
        assertEquals(200, r.status(), "accepting an invite link: " + r.body());
    }

    /** The IDs of the member's friends, from {@code GET /api/friends}. */
    protected static java.util.List<Long> friendIds(Member m) {
        Browser.Response r = m.http().get("/api/friends");
        assertEquals(200, r.status(), "GET /api/friends: " + r.body());
        return Json.array(r.body()).stream().map(u -> Json.id(u.get("id"))).toList();
    }

    /** The IDs of the member's suggestions, in order, from {@code GET /api/suggestions}. */
    protected static java.util.List<Long> suggestionIds(Member m) {
        Browser.Response r = m.http().get("/api/suggestions");
        assertEquals(200, r.status(), "GET /api/suggestions: " + r.body());
        return Json.array(r.body()).stream().map(u -> Json.id(u.get("id"))).toList();
    }

    /** A deed recorded with someone not yet on DeedLeague: its ID and its invitation's token. */
    public record InvitedDeed(long deedId, String token) {
    }

    /** Records a deed with an invitee, through the API, and returns it with its invitation token. */
    protected static InvitedDeed deedInvitation(Member creator, boolean iDidIt, int points, String description) {
        Browser.Response r = creator.http().sendWithCsrf("POST", "/api/deeds", "{\"inviteeName\":\"Someone New\",\"iDidIt\":" + iDidIt
                + ",\"description\":" + quote(description) + ",\"points\":" + points + ",\"happenedOn\":\"" + today() + "\"}");
        assertEquals(201, r.status(), "recording a deed with an invitee: " + r.body());
        Map<String, Object> deed = Json.object(r.body());
        return new InvitedDeed(Json.id(deed.get("id")), token((String) deed.get("inviteLink")));
    }

    /** Today's UTC date, as YYYY-MM-DD. */
    protected static String today() {
        return java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
    }

    /** {@code text} as a JSON string literal. */
    protected static String quote(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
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
