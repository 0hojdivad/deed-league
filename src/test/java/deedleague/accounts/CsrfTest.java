package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cross-site request forgery protection on state-changing /api requests. */
class CsrfTest extends AppTest {

    // @spec ACCT-CSRF-001
    @Test
    void stateChangingRequestsWithoutAMatchingTokenGet403() {
        Browser signedIn = browser();
        signedIn(signedIn, newPerson("Csrf Target"));
        signedIn.get("/api/me");
        for (String method : new String[] {"POST", "PUT", "PATCH", "DELETE"}) {
            assertEquals(403, signedIn.send(method, "/api/sign-out").status(), method + " without a token");
            assertEquals(403, signedIn.send(method, "/api/sign-out", "X-XSRF-TOKEN", "wrong").status(), method + " with a wrong token");
        }
        assertEquals(200, signedIn.get("/api/me").status(), "a rejected sign-out still signed the browser out");

        Browser anonymous = browser();
        assertEquals(403, anonymous.post("/api/anything").status(), "not signed in and no token: the CSRF check must come first");
    }

    // @spec ACCT-CSRF-002
    @Test
    void meSetsAReadableCsrfCookie() {
        Browser anonymous = browser();
        String cookie = anonymous.get("/api/me").setCookie("XSRF-TOKEN")
                .orElseThrow(() -> new AssertionError("/api/me set no XSRF-TOKEN cookie when not signed in"));
        assertFalse(cookie.toLowerCase().contains("httponly"), "XSRF-TOKEN must be readable by scripts");

        Browser signedIn = browser();
        signedIn(signedIn, newPerson("Csrf Holder"));
        assertTrue(signedIn.get("/api/me").setCookie("XSRF-TOKEN").isPresent(), "/api/me set no XSRF-TOKEN cookie when signed in");
    }
}
