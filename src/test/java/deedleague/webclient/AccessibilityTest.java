package deedleague.webclient;

import com.microsoft.playwright.Route;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The page's controls and announcements for assistive technology. */
class AccessibilityTest extends UiTest {

    private String tag(String selector) {
        return (String) page.locator(selector).evaluate("e => e.tagName.toLowerCase()");
    }

    // @spec WEB-A11Y-001
    @Test
    void controlsAreRealLinksAndButtons() {
        routeMe(503, "{}");
        page.navigate(url("/"));
        assertOnlyState("#unavailable");
        assertEquals("button", tag("#try-again"));

        page.unroute("**/api/me");
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        assertEquals("a", tag("#sign-in"));

        signInInPage(newPerson("Accessible"));
        assertEquals("button", tag("#sign-out"));
    }

    // @spec WEB-A11Y-002
    @Test
    void messagesAreInAPoliteLiveRegion() {
        page.navigate(url("/?signin=failed"));
        assertThat(page.locator("[aria-live=polite]")).containsText("Sign-in with Facebook didn't complete.");

        routeMe(503, "{}");
        page.navigate(url("/"));
        assertThat(page.locator("[aria-live=polite]")).containsText("could not be reached");

        page.unroute("**/api/me");
        signInInPage(newPerson("Announced"));
        page.route("**/api/sign-out", r -> r.fulfill(new Route.FulfillOptions().setStatus(500).setBody("{}")));
        page.locator("#sign-out").click();
        assertThat(page.locator("[aria-live=polite]")).containsText("Sign-out didn't work.");
    }
}
