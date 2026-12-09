package deedleague.webclient;

import deedleague.support.Browser;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Views, routing and navigation. */
class RoutingTest extends UiTest {

    // @spec WEB-ROUTE-001
    @Test
    void viewPathsServeTheFilledPage() {
        Browser b = browser();
        String home = b.get("/").body();
        for (String path : List.of("/friends", "/deeds", "/groups", "/groups/5", "/groups/anything", "/join/AbCdEfGhIjKlMnOpQrSt_-", "/join/anything")) {
            Browser.Response r = b.get(path);
            assertEquals(200, r.status(), path);
            assertEquals("no-cache", r.header("Cache-Control").orElse("").strip(), path);
            assertTrue(r.body().contains("<title>DeedLeague</title>"), path);
            assertFalse(r.body().contains("{{brand."), path);
        }
        assertEquals(404, b.get("/no-such-page").status());
        assertTrue(home.contains("id=\"friends\""), "the page has no friends view");
    }

    // @spec WEB-ROUTE-002
    @Test
    void eachPathShowsItsView() {
        signInInPage(newPerson("Viewer"));
        page.navigate(url("/friends"));
        assertThat(page.locator("#friends")).isVisible();
        assertThat(page.locator("#signed-in")).isHidden();
        page.navigate(url("/deeds"));
        assertThat(page.locator("#deeds")).isVisible();
        assertThat(page.locator("#friends")).isHidden();
        page.navigate(url("/groups"));
        assertThat(page.locator("#groups")).isVisible();
        assertThat(page.locator("#deeds")).isHidden();
        page.navigate(url("/groups/999999999"));
        assertThat(page.locator("#group")).isVisible();
        assertThat(page.locator("#groups")).isHidden();
        page.navigate(url("/join/AbCdEfGhIjKlMnOpQrSt_-"));
        assertThat(page.locator("#invitation")).isVisible();
        assertThat(page.locator("#deeds")).isHidden();
        assertThat(page.locator("#friends")).isHidden();
        page.navigate(url("/"));
        assertThat(page.locator("#signed-in")).isVisible();
        assertThat(page.locator("#friends")).isHidden();
        assertThat(page.locator("#invitation")).isHidden();
    }

    // @spec WEB-ROUTE-003, WEB-NAV-002
    @Test
    void linksChangeViewWithoutReloading() {
        signInInPage(newPerson("Navigator"));
        assertThat(page.locator("#friends-link")).isVisible();
        assertEquals("/friends", page.locator("#friends-link").getAttribute("href"));
        assertThat(page.locator("#deeds-link")).isVisible();
        assertEquals("/deeds", page.locator("#deeds-link").getAttribute("href"));
        assertThat(page.locator("#groups-link")).isVisible();
        assertEquals("/groups", page.locator("#groups-link").getAttribute("href"));
        page.evaluate("() => { window.__notReloaded = true; }");
        page.locator("#friends-link").click();
        page.waitForURL(url("/friends"));
        assertThat(page.locator("#friends")).isVisible();
        assertEquals(true, page.evaluate("() => window.__notReloaded === true"), "the page reloaded");

        page.locator("h1 a").click();
        page.waitForURL(url("/"));
        assertThat(page.locator("#signed-in")).isVisible();
        assertEquals(true, page.evaluate("() => window.__notReloaded === true"), "the page reloaded");
    }

    // @spec WEB-ROUTE-004
    @Test
    void backAndForwardMoveBetweenViews() {
        signInInPage(newPerson("Back Forward"));
        page.locator("#friends-link").click();
        assertThat(page.locator("#friends")).isVisible();
        page.goBack();
        page.waitForURL(url("/"));
        assertThat(page.locator("#signed-in")).isVisible();
        assertThat(page.locator("#friends")).isHidden();
        page.goForward();
        page.waitForURL(url("/friends"));
        assertThat(page.locator("#friends")).isVisible();
    }

    // @spec WEB-NAV-001
    @Test
    void appNameLinksHome() {
        page.navigate(url("/"));
        assertEquals("/", page.locator("h1 a").getAttribute("href"));
        assertThat(page.locator("h1 a")).hasText("DeedLeague");
    }

    // @spec WEB-NAV-002
    @Test
    void friendsLinkOnlyWhenSignedIn() {
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#friends-link")).isHidden();
        assertThat(page.locator("#deeds-link")).isHidden();
        assertThat(page.locator("#groups-link")).isHidden();
    }
}
