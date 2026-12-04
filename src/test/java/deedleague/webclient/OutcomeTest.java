package deedleague.webclient;

import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The page after Facebook sign-in fails or is cancelled. */
class OutcomeTest extends UiTest {

    static final String FAILED = "Sign-in with Facebook didn't complete. Please try again.";

    // @spec WEB-OUTCOME-001
    @Test
    void failedSignInShowsTheMessageWithTheState() {
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        // no person queued: the fake dialog cancels, and accounts redirects to /?signin=failed
        page.locator("#sign-in").click();
        assertThat(page.locator("#message")).hasText(FAILED);
        assertOnlyState("#signed-out");
    }

    // @spec WEB-OUTCOME-001
    @Test
    void failureMessageShowsAlongsideAnEarlierSession() {
        signInInPage(newPerson("Still Here"));
        page.navigate(url("/?signin=failed"));
        assertThat(page.locator("#message")).hasText(FAILED);
        assertOnlyState("#signed-in");
    }

    // @spec WEB-OUTCOME-002
    @Test
    void failureQueryIsRemovedWithoutReloading() {
        page.navigate(url("/?signin=failed"));
        assertThat(page.locator("#message")).hasText(FAILED);
        page.evaluate("window.__notReloaded = true");
        page.waitForURL(url("/"));
        assertEquals(true, page.evaluate("window.__notReloaded === true"), "the page was reloaded");
        assertThat(page.locator("#message")).hasText(FAILED);
    }
}
