package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The accounts API: /api/me, /api/sign-out and the treatment of requests that are not signed in. */
class ApiTest extends AppTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(String body) {
        // JSON is YAML, so the YAML parser reads it.
        return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(body);
    }

    // @spec ACCT-API-001
    @Test
    void meReturnsTheSignedInUser() {
        Browser b = browser();
        FakeFacebook.Person p = newPerson("Me Myself");
        signedIn(b, p);
        Browser.Response r = b.get("/api/me");
        assertEquals(200, r.status());
        Map<String, Object> me = json(r.body());
        assertEquals(Set.of("id", "displayName", "pictureUrl"), me.keySet());
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE facebook_id = ?", Long.class, p.id());
        assertEquals(id, ((Number) me.get("id")).longValue());
        assertEquals("Me Myself", me.get("displayName"));
        assertEquals(p.pictureUrl(), me.get("pictureUrl"));

        Browser noPicture = browser();
        signedIn(noPicture, new FakeFacebook.Person(newPerson("x").id(), "No Picture", null));
        Map<String, Object> me2 = json(noPicture.get("/api/me").body());
        assertTrue(me2.containsKey("pictureUrl"), "pictureUrl missing rather than null");
        assertNull(me2.get("pictureUrl"));
    }

    // @spec ACCT-API-002
    @Test
    void requestsNotSignedInGet401() {
        Browser b = browser();
        Browser.Response me = b.get("/api/me");
        for (Browser.Response r : new Browser.Response[] {me, b.get("/api/anything"), b.postWithCsrf("/api/anything")}) {
            assertEquals(401, r.status());
            assertEquals("{\"error\":\"not_signed_in\"}", r.body().replace(" ", ""));
            assertTrue(r.header("Location").isEmpty(), "redirected: " + r.header("Location"));
        }
    }

    // @spec ACCT-API-003
    @Test
    void signOutEndsTheSession() {
        Browser b = browser();
        signedIn(b, newPerson("Leaver"));
        b.get("/api/me");
        String oldSession = b.cookie("SESSION").orElseThrow();
        Browser.Response r = b.postWithCsrf("/api/sign-out");
        assertEquals(204, r.status());
        String cleared = r.setCookie("SESSION").orElseThrow(() -> new AssertionError("session cookie not cleared"));
        assertTrue(cleared.toLowerCase().contains("max-age=0"), "session cookie not cleared: " + cleared);

        Browser replay = browser();
        replay.setCookie("SESSION", oldSession);
        assertEquals(401, replay.get("/api/me").status(), "session still valid after sign-out");
    }

    // @spec ACCT-API-004
    @Test
    void signOutWhenNotSignedInIsFine() {
        Browser b = browser();
        b.get("/api/me");
        assertEquals(204, b.postWithCsrf("/api/sign-out").status());
    }

    // @spec ACCT-API-005
    @Test
    void signOutDoesNotContactFacebook() {
        Browser b = browser();
        signedIn(b, newPerson("Quiet Leaver"));
        b.get("/api/me");
        int before = facebook.requests().size();
        b.postWithCsrf("/api/sign-out");
        assertEquals(before, facebook.requests().size(), "sign-out called Facebook");
    }

    // @spec ACCT-API-006
    @Test
    void pagesNeedNoSignIn() {
        Browser b = browser();
        for (String path : new String[] {"/", "/index.html", "/some/page"}) {
            Browser.Response r = b.get(path);
            assertTrue(r.status() != 401 && r.status() != 403, path + " needs sign-in: " + r.status());
            assertTrue(r.status() < 500, path + " failed: " + r.status());
            String location = r.header("Location").orElse("");
            assertFalse(location.contains("/oauth2/") || location.contains("/login"), path + " redirects to sign-in: " + location);
        }
    }

    // @spec ACCT-API-007
    @Test
    void springSecurityPagesAreNotServed() {
        Browser b = browser();
        for (String path : new String[] {"/login", "/logout"}) {
            String body = b.get(path).body();
            assertFalse(body.contains("Please sign in") || body.contains("Login with OAuth 2.0")
                    || body.contains("Are you sure you want to log out"), path + " serves Spring Security's generated page");
        }
    }
}
