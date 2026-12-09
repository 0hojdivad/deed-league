package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Returning to an invitation page after signing in from it. */
class SignInReturnTest extends AppTest {

    static final String GOOD = "/join/AbCdEfGhIjKlMnOpQrSt_-";

    /** Starts sign-in with {@code ?return=}, completes it as {@code person} (or fails it), and returns the final redirect. */
    private Browser.Response signInReturning(Browser b, String returnPath, FakeFacebook.Person person) {
        Browser.Response start = b.get("/oauth2/authorization/facebook?return=" + URLEncoder.encode(returnPath, StandardCharsets.UTF_8));
        assertEquals(302, start.status(), start.body());
        String state = FakeFacebook.form(URI.create(start.location()).getRawQuery()).get("state");
        return person == null
                ? b.get("/login/oauth2/code/facebook?error=access_denied&state=" + state)
                : b.get("/login/oauth2/code/facebook?code=" + facebook.codeFor(person) + "&state=" + state);
    }

    // @spec ACCT-SIGNIN-004, ACCT-SIGNIN-009, FRND-PAGE-002, FRND-PAGE-003
    @Test
    void returnsToAnInvitationPage() {
        Browser.Response r = signInReturning(browser(), GOOD, newPerson("Returner"));
        assertEquals(302, r.status());
        assertEquals(GOOD, r.location());
    }

    // @spec ACCT-SIGNIN-005, FRND-PAGE-010
    @Test
    void failedSignInReturnsToTheInvitationWithTheFailure() {
        Browser.Response r = signInReturning(browser(), GOOD, null);
        assertEquals(302, r.status());
        assertEquals(GOOD + "?signin=failed", r.location());
    }

    // @spec ACCT-SIGNIN-009, FRND-PAGE-003
    @Test
    void anyOtherReturnPathGoesHome() {
        for (String bad : List.of("/join/short", GOOD + "x", GOOD + "/more", GOOD + "?a=1", "/join/AbCdEfGhIjKlMnOpQrSt%2F-",
                "//evil.example/join/AbCdEfGhIjKlMnOpQrSt_-", "https://evil.example" + GOOD, "/friends", "/\\evil.example",
                "/JOIN/AbCdEfGhIjKlMnOpQrSt_-", "/join/AbCdEfGhIjKlMnOpQrSt.-", "")) {
            Browser.Response ok = signInReturning(browser(), bad, newPerson("Bad Return"));
            assertEquals("/", ok.location(), "return=" + bad);
            Browser.Response failed = signInReturning(browser(), bad, null);
            assertEquals("/?signin=failed", failed.location(), "return=" + bad);
        }
    }

    // @spec ACCT-SIGNIN-004
    @Test
    void noReturnPathStillGoesHome() {
        Browser b = browser();
        Browser.Response r = signIn(b, newPerson("Plain Signer"));
        assertEquals("/", r.location());
        assertTrue(b.get("/api/me").status() == 200);
    }
}
