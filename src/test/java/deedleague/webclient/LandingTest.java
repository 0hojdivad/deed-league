package deedleague.webclient;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.BoundingBox;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The landing view (signed out, at /): a full-screen hero, and the compact header everywhere else. */
class LandingTest extends UiTest {

    private static double px(Page p, String selector, String property) {
        return Double.parseDouble(((String) p.locator(selector).evaluate("(e, prop) => getComputedStyle(e)[prop]", property)).replace("px", ""));
    }

    private double innerHeight() {
        return ((Number) page.evaluate("() => window.innerHeight")).doubleValue();
    }

    private void openLanding(int width, int height) {
        page.setViewportSize(width, height);
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
    }

    private static double centre(BoundingBox b) {
        return b.x + b.width / 2;
    }

    /** The compact header: a 48px logo beside the name. */
    private static void assertCompact(Page p) {
        assertThat(p.locator("#logo")).isVisible();
        assertEquals(48, p.locator("#logo").boundingBox().height, 0.5, "not the compact header's logo");
        assertTrue(px(p, "h1", "fontSize") < 48, "the hero's large name is shown");
    }

    // @spec WEB-LAND-001, WEB-STYLE-013
    @Test
    void heroFillsTheScreenWithTheCardAtTheBottom() {
        openLanding(375, 800);
        double height = innerHeight();
        BoundingBox column = page.locator("main").boundingBox();
        assertTrue(column.height >= height - 1, "the hero does not fill the screen: " + column.height + " of " + height);
        BoundingBox logo = page.locator("#logo").boundingBox();
        assertEquals(96, logo.height, 0.5, "the landing logo is not 96px");
        BoundingBox name = page.locator("h1").boundingBox();
        BoundingBox tagline = page.locator("#tagline").boundingBox();
        double middle = centre(column);
        for (BoundingBox b : new BoundingBox[] {logo, name, tagline}) {
            assertEquals(middle, centre(b), 2, "not centred");
        }
        BoundingBox card = page.locator("#signed-out").boundingBox();
        assertTrue(card.y > tagline.y + tagline.height, "the card is not below the tagline");
        assertTrue(card.y + card.height >= height - 40 && card.y + card.height <= height + 0.5,
                "the card is not at the bottom of the screen: ends at " + (card.y + card.height) + " of " + height);
        assertTrue(name.y < height / 2, "the name is not in the upper part");
    }

    // @spec WEB-LAND-001
    @Test
    void heightIsTheOneVisibleWithToolbars() {
        page.navigate(url("/"));
        // svh is the height left visible while a phone browser shows its toolbars.
        Object usesSvh = page.evaluate("() => [...document.styleSheets].flatMap(s => { try { return [...s.cssRules]; } catch { return []; } })"
                + ".some(r => r.cssText.includes('min-height: 100svh'))");
        assertEquals(true, usesSvh, "the hero's height is not the small viewport height (100svh)");
    }

    // @spec WEB-LAND-002
    @Test
    void nameIsVeryLarge() {
        openLanding(375, 800);
        double hero = px(page, "h1", "fontSize");
        assertTrue(hero >= 48, "the landing name is only " + hero + "px");
        signInInPage(newPerson("Name Measurer"));
        double compact = px(page, "h1", "fontSize");
        assertTrue(hero >= 2 * compact, "the landing name (" + hero + "px) is not twice the compact one (" + compact + "px)");
    }

    // @spec WEB-LAND-003
    @Test
    void signInIsInThumbReachWithoutScrolling() {
        for (int height : new int[] {900, 800, 667}) {
            openLanding(375, height);
            BoundingBox button = page.locator("#sign-in").boundingBox();
            assertTrue(button.y >= 0 && button.y + button.height <= innerHeight() + 0.5,
                    "Sign in with Facebook is not fully visible at 375x" + height);
            assertEquals(0, ((Number) page.evaluate("() => window.scrollY")).intValue());
        }
    }

    // @spec WEB-LAND-004
    @Test
    void otherViewsKeepTheCompactHeader() {
        page.setViewportSize(375, 800);
        page.navigate(url("/join/AbCdEfGhIjKlMnOpQrSt_-"));
        assertThat(page.locator("#invitation")).isVisible();
        assertCompact(page);

        routeMe(503, "{}");
        page.navigate(url("/"));
        assertOnlyState("#unavailable");
        assertCompact(page);
        page.unroute("**/api/me");

        signInInPage(newPerson("Compact Viewer"));
        assertCompact(page);

        try (BrowserContext noScript = newContext(false)) {
            Page p = noScript.newPage();
            p.setViewportSize(375, 800);
            p.navigate(url("/"));
            assertThat(p.locator("#needs-javascript")).isVisible();
            assertCompact(p);
        }
    }

    // @spec WEB-LAND-004
    @Test
    void checkingShowsTheCompactHeader() {
        page.setViewportSize(375, 800);
        page.addInitScript("""
                const realFetch = window.fetch;
                window.fetch = (input, init) => {
                  const u = typeof input === 'string' ? input : input.url;
                  if (u.endsWith('/api/me')) {
                    return new Promise((resolve) => setTimeout(() => resolve(realFetch(input, init)), 1500));
                  }
                  return realFetch(input, init);
                };
                """);
        page.navigate(url("/"));
        assertThat(page.locator("#checking")).isVisible();
        assertCompact(page);
        assertOnlyState("#signed-out");
        assertEquals(96, page.locator("#logo").boundingBox().height, 0.5, "the hero did not follow");
    }

    // @spec WEB-LAND-005
    @Test
    void switchesWithoutReloading() {
        page.setViewportSize(375, 800);
        page.navigate(url("/join/AbCdEfGhIjKlMnOpQrSt_-"));
        assertThat(page.locator("#invitation")).isVisible();
        assertCompact(page);
        page.evaluate("() => { window.__notReloaded = true; }");
        page.locator("h1 a").click();
        page.waitForURL(url("/"));
        assertOnlyState("#signed-out");
        assertEquals(96, page.locator("#logo").boundingBox().height, 0.5, "the hero was not shown");
        page.goBack();
        assertThat(page.locator("#invitation")).isVisible();
        assertCompact(page);
        assertEquals(true, page.evaluate("() => window.__notReloaded === true"), "the page reloaded");
    }

    // @spec WEB-LAND-006
    @Test
    void shortScreensScrollWithoutOverlap() {
        openLanding(667, 375);
        BoundingBox tagline = page.locator("#tagline").boundingBox();
        BoundingBox card = page.locator("#signed-out").boundingBox();
        assertTrue(card.y >= tagline.y + tagline.height, "the card overlaps the tagline");
        BoundingBox name = page.locator("h1").boundingBox();
        assertTrue(name.y + name.height <= tagline.y + 0.5, "the name overlaps the tagline");
        assertTrue(((Number) page.evaluate("() => document.documentElement.scrollHeight")).doubleValue() > innerHeight(),
                "the page does not scroll on a short screen");
    }

    // @spec WEB-LAND-007
    @Test
    void messagesSitAboveTheCard() {
        page.setViewportSize(375, 800);
        page.navigate(url("/?signin=failed"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#message")).hasText("Sign-in with Facebook didn't complete. Please try again.");
        BoundingBox message = page.locator("#message").boundingBox();
        BoundingBox card = page.locator("#signed-out").boundingBox();
        assertTrue(message.y + message.height <= card.y + 0.5, "the message is not above the card");
        assertTrue(card.y - (message.y + message.height) <= 24, "the message is not just above the card");
        assertTrue(message.y >= 0 && message.y + message.height <= innerHeight(), "the message is off the screen");
    }

    // @spec WEB-BRAND-007
    @Test
    void logoAboveTheNameOnTheLandingViewAndBesideItElsewhere() {
        openLanding(375, 800);
        BoundingBox logo = page.locator("#logo").boundingBox();
        BoundingBox name = page.locator("h1").boundingBox();
        assertTrue(logo.y + logo.height <= name.y + 0.5, "the logo is not above the name on the landing view");
        signInInPage(newPerson("Logo Beside"));
        logo = page.locator("#logo").boundingBox();
        name = page.locator("h1").boundingBox();
        double logoMiddle = logo.y + logo.height / 2;
        assertTrue(logoMiddle >= name.y - 1 && logoMiddle <= name.y + name.height + 1, "the logo is not beside the name");
        assertTrue(logo.x + logo.width <= name.x + 0.5, "the logo is not before the name");
    }
}
