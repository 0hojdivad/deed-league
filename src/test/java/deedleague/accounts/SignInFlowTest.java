package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Facebook sign-in flow, run against the fake Facebook. */
class SignInFlowTest extends AppTest {

    @AfterEach
    void restoreFacebook() {
        facebook.failTokens(false);
        facebook.failMe(false);
    }

    private String apiVersion() {
        String v = environment.getProperty("deedleague.facebook.api-version");
        assertTrue(v != null && v.matches("v\\d+\\.\\d+"), "no pinned Graph API version (deedleague.facebook.api-version): " + v);
        return v;
    }

    // @spec ACCT-SIGNIN-001
    @Test
    void redirectsToFacebookAskingOnlyForPublicProfile() {
        Browser.Response r = browser().get("/oauth2/authorization/facebook");
        assertEquals(302, r.status());
        URI location = URI.create(r.location());
        assertTrue(r.location().startsWith(facebook.baseUrl() + "/" + apiVersion() + "/dialog/oauth"),
                "not Facebook's login dialog: " + location);
        Map<String, String> q = FakeFacebook.form(location.getRawQuery());
        assertEquals("public_profile", q.get("scope"), "requested scopes");
        assertEquals(CLIENT_ID, q.get("client_id"));
        assertEquals("code", q.get("response_type"));
    }

    // @spec ACCT-SIGNIN-002
    @Test
    void usesThePinnedGraphApiVersionThroughout() {
        String version = apiVersion();
        int before = facebook.requests().size();
        Browser b = browser();
        signedIn(b, newPerson("Version Tester"));
        List<FakeFacebook.Request> calls = facebook.requestsAfter(before);
        assertFalse(calls.isEmpty(), "no calls to Facebook");
        for (FakeFacebook.Request call : calls) {
            assertTrue(call.path().startsWith("/" + version + "/"), "call not at " + version + ": " + call.path());
        }
    }

    // @spec ACCT-SIGNIN-003
    @Test
    void exchangesTheCodeAndReadsIdNameAndPicture() {
        int before = facebook.requests().size();
        Browser b = browser();
        String state = startSignIn(b);
        String code = facebook.codeFor(newPerson("Exchange Tester"));
        b.get("/login/oauth2/code/facebook?code=" + code + "&state=" + state);

        List<FakeFacebook.Request> calls = facebook.requestsAfter(before);
        assertTrue(calls.stream().anyMatch(c -> c.method().equals("POST") && c.path().endsWith("/oauth/access_token")
                && c.body().contains(code)), "code not exchanged at the token endpoint: " + calls);
        FakeFacebook.Request me = calls.stream().filter(c -> c.path().endsWith("/me")).findFirst()
                .orElseThrow(() -> new AssertionError("Graph API /me not called: " + calls));
        String fields = FakeFacebook.form(me.query()).getOrDefault("fields", "");
        assertTrue(List.of(fields.split(",")).containsAll(List.of("id", "name", "picture")), "/me fields: " + fields);
        assertEquals("Bearer " + FakeFacebook.tokenFor(code), me.authorization());
    }

    // @spec ACCT-SIGNIN-004
    @Test
    void successfulSignInSignsInAndGoesHome() {
        Browser b = browser();
        FakeFacebook.Person person = newPerson("Home Tester");
        Browser.Response r = signIn(b, person);
        assertEquals(302, r.status());
        assertEquals("/", URI.create(r.location()).getPath());
        assertEquals(null, URI.create(r.location()).getQuery(), "unexpected query on redirect: " + r.location());
        Browser.Response me = b.get("/api/me");
        assertEquals(200, me.status());
        assertTrue(me.body().contains("Home Tester"), me.body());
    }

    private void assertFailedSignIn(Browser b, Browser.Response r) {
        assertEquals(302, r.status());
        URI location = URI.create(r.location());
        assertEquals("/", location.getPath());
        assertEquals("signin=failed", location.getQuery());
        assertEquals(401, b.get("/api/me").status(), "browser signed in after a failed sign-in");
    }

    // @spec ACCT-SIGNIN-005
    @Test
    void cancelledSignInFails() {
        Browser b = browser();
        String state = startSignIn(b);
        assertFailedSignIn(b, b.get("/login/oauth2/code/facebook?error=access_denied&error_code=200"
                + "&error_description=Permissions+error&error_reason=user_denied&state=" + state));
    }

    // @spec ACCT-SIGNIN-005
    @Test
    void failedCodeExchangeFails() {
        facebook.failTokens(true);
        Browser b = browser();
        assertFailedSignIn(b, signIn(b, newPerson("Token Failure")));
    }

    // @spec ACCT-SIGNIN-005
    @Test
    void failedMeRequestFails() {
        facebook.failMe(true);
        Browser b = browser();
        assertFailedSignIn(b, signIn(b, newPerson("Me Failure")));
    }

    // @spec ACCT-SIGNIN-006
    @Test
    void accessTokenIsNotStored() {
        Browser b = browser();
        String state = startSignIn(b);
        String code = facebook.codeFor(newPerson("Token Keeper"));
        b.get("/login/oauth2/code/facebook?code=" + code + "&state=" + state);
        assertEquals(200, b.get("/api/me").status());

        String token = FakeFacebook.tokenFor(code);
        Integer inUsers = jdbc.queryForObject("SELECT count(*) FROM users WHERE users::text LIKE ?", Integer.class, "%" + token + "%");
        assertEquals(0, inUsers, "token stored in users");
        List<byte[]> attributes = jdbc.queryForList("SELECT attribute_bytes FROM spring_session_attributes", byte[].class);
        for (byte[] bytes : attributes) {
            assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains(token), "token stored in a session");
        }
    }

    // @spec ACCT-SIGNIN-009
    @Test
    void failedSignInLeavesAnEarlierSessionAlone() {
        Browser b = browser();
        signedIn(b, newPerson("Already Here"));
        String state = startSignIn(b);
        b.get("/login/oauth2/code/facebook?error=access_denied&state=" + state);
        Browser.Response me = b.get("/api/me");
        assertEquals(200, me.status(), "earlier session lost after a cancelled sign-in");
        assertTrue(me.body().contains("Already Here"));
    }

    // @spec ACCT-SESS-004
    @Test
    void signInIssuesANewSessionId() {
        Browser b = browser();
        String state = startSignIn(b);
        String before = b.cookie("SESSION").orElse("");
        b.get("/login/oauth2/code/facebook?code=" + facebook.codeFor(newPerson("Fixation Tester")) + "&state=" + state);
        String after = b.cookie("SESSION").orElseThrow(() -> new AssertionError("no session cookie after sign-in"));
        assertNotEquals(before, after, "session ID not changed at sign-in");
    }
}
