package deedleague.webclient;

import com.microsoft.playwright.Route;
import deedleague.support.Browser;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the friends, deeds, groups and group views do when one of their requests fails. */
class ViewFailureTest extends UiTest {

    static final String FAILED = "That didn't work. Please try again.";

    private static void fail(Route r) {
        r.fulfill(new Route.FulfillOptions().setStatus(500).setContentType("application/json").setBody("{\"error\":\"internal_error\"}"));
    }

    private long count(String method, String path) {
        return requests.stream().filter(r -> r.equals(method + " " + url(path))).count();
    }

    private long meRequests() {
        return count("GET", "/api/me");
    }

    /** Opens {@code path} signed in, and returns how many times /api/me had been asked before it was opened. */
    private long open(Member me, String path, String view) {
        signInInPage(me.facebook());
        long before = meRequests();
        page.navigate(url(path));
        assertThat(page.locator(view)).isVisible();
        return before;
    }

    /**
     * Waits long enough for a loop to show itself, then checks GET /api/me was asked twice since
     * {@code meBefore} (loading the page, then once for the failed filling) and the failing request once.
     */
    private void assertNoLoop(long meBefore, String method, String failingPath, long failingTimes) {
        page.waitForTimeout(1500);
        assertEquals(meBefore + 2, meRequests(), "GET /api/me was not asked exactly once for the failed filling");
        assertEquals(failingTimes, count(method, failingPath), "the failing request was sent again by itself");
    }

    // @spec WEB-FAIL-001, WEB-FAIL-003
    @Test
    void friendsViewKeepsItselfAndSaysSo() {
        Member me = member("Failing Friends");
        page.route("**/api/suggestions", ViewFailureTest::fail);
        page.route("**/api/balances", ViewFailureTest::fail);
        long before = open(me, "/friends", "#friends");
        assertThat(page.locator("#message")).hasText(FAILED);
        assertThat(page.locator("#friends")).isVisible();
        // Two of the filling's requests failed, but GET /api/me is asked only once more.
        assertNoLoop(before, "GET", "/api/suggestions", 1);
        assertEquals(1, count("GET", "/api/balances"));
    }

    // @spec WEB-FAIL-001, WEB-FAIL-003
    @Test
    void deedsViewKeepsItselfAndSaysSo() {
        Member me = member("Failing Deeds");
        page.route("**/api/deeds", ViewFailureTest::fail);
        long before = open(me, "/deeds", "#deeds");
        assertThat(page.locator("#message")).hasText(FAILED);
        assertThat(page.locator("#deeds")).isVisible();
        assertNoLoop(before, "GET", "/api/deeds", 1);
    }

    // @spec WEB-FAIL-001, WEB-FAIL-003
    @Test
    void groupsViewKeepsItselfAndSaysSo() {
        Member me = member("Failing Groups");
        page.route("**/api/groups", ViewFailureTest::fail);
        long before = open(me, "/groups", "#groups");
        assertThat(page.locator("#message")).hasText(FAILED);
        assertThat(page.locator("#groups")).isVisible();
        assertNoLoop(before, "GET", "/api/groups", 1);
    }

    // @spec WEB-FAIL-001, WEB-FAIL-003
    @Test
    void groupViewKeepsItselfAndSaysSo() {
        Member me = member("Failing Group View");
        Browser.Response g = me.http().sendWithCsrf("POST", "/api/groups", "{\"name\":\"Wobbly\"}");
        long id = Json.id(Json.object(g.body()).get("id"));
        page.route("**/api/groups/" + id + "/suggestions", ViewFailureTest::fail);
        long before = open(me, "/groups/" + id, "#group");
        assertThat(page.locator("#message")).hasText(FAILED);
        assertThat(page.locator("#group-name")).hasText("Wobbly");
        assertNoLoop(before, "GET", "/api/groups/" + id + "/suggestions", 1);
    }

    // @spec WEB-FAIL-001
    @Test
    void groupNotFoundIsNotAFailure() {
        Member me = member("Lost But Fine");
        long before = open(me, "/groups/999999999", "#group");
        assertThat(page.locator("#group-not-found")).isVisible();
        page.waitForTimeout(1000);
        assertEquals(before + 1, meRequests(), "a missing group was treated as a failure");
        assertThat(page.locator("#message")).hasText("");
    }

    // @spec WEB-FAIL-002
    @Test
    void anEndedSessionShowsSignedOut() {
        Member me = member("Expired Session");
        page.route("**/api/deeds", ViewFailureTest::fail);
        AtomicInteger seen = new AtomicInteger();
        signInInPage(me.facebook());
        page.route("**/api/me", r -> {
            if (seen.incrementAndGet() == 1) {
                r.resume();
            } else {
                r.fulfill(new Route.FulfillOptions().setStatus(401).setContentType("application/json").setBody("{\"error\":\"unauthenticated\"}"));
            }
        });
        page.navigate(url("/deeds"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#deeds")).isHidden();
    }

    // @spec WEB-FAIL-002
    @Test
    void anUnreachableAppShowsUnavailable() {
        Member me = member("Unreachable App");
        page.route("**/api/groups", ViewFailureTest::fail);
        AtomicInteger seen = new AtomicInteger();
        signInInPage(me.facebook());
        page.route("**/api/me", r -> {
            if (seen.incrementAndGet() == 1) {
                r.resume();
            } else {
                r.fulfill(new Route.FulfillOptions().setStatus(503).setContentType("application/json").setBody("{}"));
            }
        });
        page.navigate(url("/groups"));
        assertOnlyState("#unavailable");
    }

    // @spec WEB-FAIL-003
    @Test
    void actingOnTheKeptViewFillsItAgain() {
        Member me = member("Acting Again");
        Member pal = member("Acting Pal");
        befriend(me, pal);
        // The view fills itself; the refill after recording the first deed fails; then all is well.
        AtomicInteger deedsAsked = new AtomicInteger();
        page.route("**/api/deeds", r -> {
            if (r.request().method().equals("GET") && deedsAsked.incrementAndGet() == 2) {
                fail(r);
            } else {
                r.resume();
            }
        });
        open(me, "/deeds", "#deeds");
        assertThat(page.locator("#deed-with option[value='" + pal.id() + "']")).hasCount(1);
        page.locator("#deed-with").selectOption(String.valueOf(pal.id()));
        page.locator("#new-description").fill("Fixed the gate");
        page.locator("#new-points").fill("10");
        page.locator("#record").click();
        assertThat(page.locator("#message")).hasText(FAILED);
        assertThat(page.locator("#waiting-on-them > li")).hasCount(0);
        page.locator("#new-description").fill("Mended the fence");
        page.locator("#record").click();
        assertThat(page.locator("#waiting-on-them > li")).hasCount(2);
        assertThat(page.locator("#waiting-on-them")).containsText("Fixed the gate");
    }

    // @spec WEB-FAIL-004
    @Test
    void aFailureAfterLeavingTheViewIsIgnored() {
        Member me = member("Quick Leaver");
        signInInPage(me.facebook());
        // In the page, the suggestions request fails only 1.5 seconds after it is made.
        page.addInitScript("""
                const realFetch = window.fetch;
                window.fetch = (input, init) => {
                  const u = typeof input === 'string' ? input : input.url;
                  if (u.includes('/api/suggestions')) {
                    return new Promise((_, reject) => setTimeout(() => reject(new TypeError('late failure')), 1500));
                  }
                  return realFetch(input, init);
                };
                """);
        page.navigate(url("/friends"));
        assertThat(page.locator("#friends")).isVisible();
        page.locator("h1 a").click();
        assertThat(page.locator("#signed-in")).isVisible();
        long after = meRequests();
        page.waitForTimeout(2500);
        assertEquals(after, meRequests(), "the late failure asked who is signed in");
        assertThat(page.locator("#signed-in")).isVisible();
        assertThat(page.locator("#message")).hasText("");
    }
}
