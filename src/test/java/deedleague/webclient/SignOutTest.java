package deedleague.webclient;

import com.microsoft.playwright.Request;
import com.microsoft.playwright.Route;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Signing out from the page. */
class SignOutTest extends UiTest {

    static final String DIDNT_WORK = "Sign-out didn't work. Please try again.";

    private String xsrfCookie() {
        return context.cookies(url("/")).stream().filter(c -> c.name.equals("XSRF-TOKEN"))
                .findFirst().orElseThrow(() -> new AssertionError("no XSRF-TOKEN cookie")).value;
    }

    // @spec WEB-SIGNOUT-001
    @Test
    void sendsTheCsrfTokenFromTheCookie() {
        signInInPage(newPerson("Token Sender"));
        String token = xsrfCookie();
        Request post = page.waitForRequest(r -> r.method().equals("POST") && r.url().endsWith("/api/sign-out"),
                () -> page.locator("#sign-out").click());
        assertEquals(token, post.headerValue("x-xsrf-token"));
    }

    // @spec WEB-SIGNOUT-002
    @Test
    void signedOutAfter204WithoutAskingAgain() {
        signInInPage(newPerson("Leaver"));
        long before = count("GET /api/me");
        page.locator("#sign-out").click();
        assertOnlyState("#signed-out");
        assertEquals(before, count("GET /api/me"), "asked /api/me again after a 204");
        assertEquals(401, browserWithCookies().get("/api/me").status(), "session not ended on the server");
    }

    // @spec WEB-SIGNOUT-003
    @Test
    void staleTokenGetsOneRetryWithAFreshToken() {
        signInInPage(newPerson("Stale Token"));
        AtomicInteger posts = new AtomicInteger();
        page.route("**/api/sign-out", r -> {
            if (posts.incrementAndGet() == 1) {
                r.fulfill(new Route.FulfillOptions().setStatus(403).setContentType("application/json").setBody("{\"error\":\"forbidden\"}"));
            } else {
                r.resume();
            }
        });
        page.locator("#sign-out").click();
        assertOnlyState("#signed-out");
        assertEquals(2, posts.get(), "sign-out attempts");
        int firstPost = indexOf("POST /api/sign-out", 0);
        int refresh = indexOf("GET /api/me", firstPost + 1);
        int secondPost = indexOf("POST /api/sign-out", refresh + 1);
        assertEquals(true, firstPost >= 0 && refresh > firstPost && secondPost > refresh, "order of requests: " + requests);
    }

    // @spec WEB-SIGNOUT-004
    @Test
    void failedSignOutSaysSoAndStaysSignedIn() {
        signInInPage(newPerson("Stuck In"));
        page.route("**/api/sign-out", r -> r.fulfill(new Route.FulfillOptions().setStatus(403).setBody("{}")));
        page.locator("#sign-out").click();
        assertThat(page.locator("#message")).hasText(DIDNT_WORK);
        assertOnlyState("#signed-in");

        page.unroute("**/api/sign-out");
        page.route("**/api/sign-out", r -> r.fulfill(new Route.FulfillOptions().setStatus(500).setBody("{}")));
        page.locator("#sign-out").click();
        assertThat(page.locator("#message")).hasText(DIDNT_WORK);
        assertOnlyState("#signed-in");
    }

    // @spec WEB-SIGNOUT-005
    @Test
    void signOutIsDisabledWhileInFlight() {
        signInInPage(newPerson("Patient"));
        List<Route> held = new ArrayList<>();
        page.route("**/api/sign-out", held::add);
        page.locator("#sign-out").click();
        assertThat(page.locator("#sign-out")).isDisabled();
        page.waitForCondition(() -> !held.isEmpty());
        held.forEach(Route::resume);
        assertOnlyState("#signed-out");
    }

    // @spec WEB-SIGNOUT-006
    @Test
    void endedSessionDuringTheRetryShowsSignedOut() {
        signInInPage(newPerson("Already Gone"));
        AtomicInteger posts = new AtomicInteger();
        page.route("**/api/sign-out", r -> {
            posts.incrementAndGet();
            r.fulfill(new Route.FulfillOptions().setStatus(403).setBody("{}"));
        });
        routeMe(401, "{\"error\":\"not_signed_in\"}");
        page.locator("#sign-out").click();
        assertOnlyState("#signed-out");
        assertEquals(1, posts.get(), "sign-out retried after /api/me said 401");
    }

    private int indexOf(String request, int from) {
        for (int i = from; i < requests.size(); i++) {
            String r = requests.get(i);
            String method = request.substring(0, request.indexOf(' '));
            if (r.startsWith(method + " ") && r.endsWith(request.substring(request.indexOf(' ') + 1))) {
                return i;
            }
        }
        return -1;
    }

    /** A plain HTTP client holding the page's cookies, to check the server's view. */
    private deedleague.support.Browser browserWithCookies() {
        deedleague.support.Browser b = browser();
        context.cookies(url("/")).forEach(c -> b.setCookie(c.name, c.value));
        return b;
    }
}
