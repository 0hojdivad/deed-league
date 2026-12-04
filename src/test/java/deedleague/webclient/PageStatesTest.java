package deedleague.webclient;

import com.microsoft.playwright.Route;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page's four states and how it moves between them. */
class PageStatesTest extends UiTest {

    private static final Pattern UNREACHABLE = Pattern.compile("could not be reached", Pattern.CASE_INSENSITIVE);

    /** Holds every GET /api/me until the test lets it through. */
    private List<Route> holdMe() {
        List<Route> held = new ArrayList<>();
        page.route("**/api/me", held::add);
        return held;
    }

    // @spec WEB-STATE-001
    @Test
    void asksApiMeOnLoad() {
        page.waitForRequest(r -> r.url().endsWith("/api/me") && r.method().equals("GET"), () -> page.navigate(url("/")));
    }

    // @spec WEB-STATE-002
    @Test
    void showsCheckingWhileWaiting() {
        List<Route> held = holdMe();
        page.navigate(url("/"));
        assertThat(page.locator("#checking")).hasText("Checking sign-in…");
        assertOnlyState("#checking");
        page.waitForCondition(() -> !held.isEmpty());
        held.forEach(Route::resume);
        assertOnlyState("#signed-out");
    }

    // @spec WEB-STATE-003
    @Test
    void signedInShowsNamePictureAndSignOut() {
        servePictures();
        signInInPage(personWithPicture("Sam Jones"));
        assertThat(page.locator("#signed-in")).containsText("Signed in as");
        assertThat(page.locator("#display-name")).hasText("Sam Jones");
        assertThat(page.locator("#picture")).isVisible();
        assertTrue((Boolean) page.locator("#picture").evaluate("img => img.complete && img.naturalWidth > 0"), "picture not loaded");
        assertThat(page.locator("#sign-out")).hasText("Sign out");
        assertOnlyState("#signed-in");
    }

    // @spec WEB-STATE-004
    @Test
    void signedOutShowsTheSignInLink() {
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#sign-in")).hasText("Sign in with Facebook");
        assertThat(page.locator("#sign-in")).hasAttribute("href", "/oauth2/authorization/facebook");

        // and the link really signs in, end to end
        facebook.approveNextDialog(newPerson("Link Follower"));
        page.locator("#sign-in").click();
        page.waitForURL(url("/"));
        assertThat(page.locator("#display-name")).hasText("Link Follower");
    }

    // @spec WEB-STATE-005
    @Test
    void otherAnswersOrFailuresShowUnavailable() {
        routeMe(500, "{\"error\":\"internal_error\"}");
        page.navigate(url("/"));
        assertOnlyState("#unavailable");
        assertThat(page.locator("#unavailable")).containsText(UNREACHABLE);
        assertThat(page.locator("#try-again")).hasText("Try again");

        page.unroute("**/api/me");
        page.route("**/api/me", Route::abort);
        page.reload();
        assertOnlyState("#unavailable");
    }

    // @spec WEB-STATE-006
    @Test
    void tryAgainAsksAgain() {
        routeMe(503, "{}");
        page.navigate(url("/"));
        assertOnlyState("#unavailable");
        page.unroute("**/api/me");
        page.locator("#try-again").click();
        assertOnlyState("#signed-out");
    }

    // @spec WEB-STATE-007
    @Test
    void tryAgainIsDisabledWhileAsking() {
        routeMe(503, "{}");
        page.navigate(url("/"));
        assertOnlyState("#unavailable");
        page.unroute("**/api/me");
        List<Route> held = holdMe();
        page.locator("#try-again").click();
        assertThat(page.locator("#try-again")).isDisabled();
        page.waitForCondition(() -> !held.isEmpty());
        held.forEach(Route::resume);
        assertOnlyState("#signed-out");
    }

    // @spec WEB-STATE-008
    @Test
    void exactlyOneStateAtATime() {
        List<Route> held = holdMe();
        page.navigate(url("/"));
        assertOnlyState("#checking");
        page.waitForCondition(() -> !held.isEmpty());
        held.forEach(Route::resume);
        assertOnlyState("#signed-out");
        page.unroute("**/api/me");
        routeMe(500, "{}");
        page.reload();
        assertOnlyState("#unavailable");
        page.unroute("**/api/me");
        signInInPage(newPerson("One State"));
        assertOnlyState("#signed-in");
    }

    // @spec WEB-STATE-009
    @Test
    void asksAgainWhenShownFromTheBackForwardCache() {
        signInInPage(newPerson("Back Button"));
        page.navigate(url("/app.js"));
        long before = count("GET /api/me");
        page.goBack();
        page.waitForCondition(() -> count("GET /api/me") > before);
        assertOnlyState("#signed-in");
    }

    // @spec WEB-STATE-010
    @Test
    void noAnswerWithinTenSecondsShowsUnavailable() {
        holdMe();
        long start = System.nanoTime();
        page.navigate(url("/"));
        assertOnlyState("#checking");
        assertThat(page.locator("#unavailable")).isVisible(new com.microsoft.playwright.assertions.LocatorAssertions.IsVisibleOptions().setTimeout(15_000));
        long seconds = (System.nanoTime() - start) / 1_000_000_000L;
        assertTrue(seconds >= 9, "gave up after only " + seconds + "s");
        assertOnlyState("#unavailable");
    }

    // @spec WEB-STATE-011
    @Test
    void unreadableMeBodyShowsUnavailable() {
        for (String body : List.of("not json", "{\"id\":1}", "[]", "{\"displayName\":42}")) {
            page.unroute("**/api/me");
            routeMe(200, body);
            page.navigate(url("/"));
            assertOnlyState("#unavailable");
        }
        assertEquals(0, page.locator("#display-name:visible").count());
    }
}
