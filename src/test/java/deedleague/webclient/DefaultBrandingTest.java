package deedleague.webclient;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import deedleague.support.Browser;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page under the default branding (no BRAND_* variables set). */
class DefaultBrandingTest extends UiTest {

    static final String NAME = "DeedLeague";
    static final String TAGLINE = "Track your good deeds and see who is the best";
    static final String LOGO = "/brand/logo.svg";

    // @spec WEB-BRAND-001, WEB-BRAND-005, WEB-BRAND-006
    @Test
    void nameIsTheTitleAndOnlyHeadingWithTheTaglineAfterIt() {
        page.navigate(url("/"));
        assertThat(page).hasTitle(NAME);
        assertThat(page.locator("h1")).hasCount(1);
        assertThat(page.locator("h1")).hasText(NAME);
        assertThat(page.locator("#tagline")).hasText(TAGLINE);
        assertEquals("tagline", page.locator("h1").evaluate("h => h.nextElementSibling && h.nextElementSibling.id"),
                "the tagline does not directly follow the h1");
    }

    // @spec WEB-BRAND-001, WEB-BRAND-007
    @Test
    void logoIsBesideTheNameAndIsTheIcon() {
        page.navigate(url("/"));
        assertThat(page.locator("#logo")).isVisible();
        assertEquals(LOGO, page.locator("#logo").getAttribute("src"));
        assertEquals("", page.locator("#logo").getAttribute("alt"));
        assertEquals(LOGO, page.locator("link[rel=icon]").getAttribute("href"));
        assertEquals(page.locator("h1").evaluate("h => h.parentElement === document.getElementById('logo').parentElement"), true,
                "the logo and the name are not side by side in the header");
    }

    // @spec WEB-BRAND-009
    @Test
    void brandShowsWithJavaScriptOff() {
        try (BrowserContext noScript = newContext(false)) {
            Page p = noScript.newPage();
            p.navigate(url("/"));
            assertThat(p).hasTitle(NAME);
            assertThat(p.locator("h1")).hasText(NAME);
            assertThat(p.locator("#tagline")).hasText(TAGLINE);
            assertThat(p.locator("#logo")).isVisible();
        }
    }

    // @spec WEB-BRAND-010, WEB-BRAND-011
    @Test
    void brandStylesheetCarriesTheDefaultColours() {
        Browser.Response r = browser().get("/brand.css");
        assertEquals(200, r.status());
        assertTrue(r.header("Content-Type").orElse("").startsWith("text/css"), "not CSS: " + r.header("Content-Type"));
        String css = r.body().replaceAll("\\s+", "").toLowerCase();
        for (String d : new String[]{"--brand-primary:#9b5de5;", "--brand-secondary:#ff8c42;", "--brand-accent:#3a86ff;",
                "--brand-primary-ink:#000000;", "--brand-secondary-ink:#000000;", "--brand-accent-ink:#000000;"}) {
            assertTrue(css.contains(d), "missing " + d + " in " + r.body());
        }
    }

    // @spec WEB-BRAND-012
    @Test
    void themeColourIsThePrimaryColourInTheServedHtml() {
        String html = browser().get("/").body();
        assertTrue(Pattern.compile("<meta\\s+name=\"theme-color\"\\s+content=\"#9B5DE5\"", Pattern.CASE_INSENSITIVE).matcher(html).find(),
                "no theme-color #9B5DE5 in the served page");
    }

    // @spec WEB-BRAND-013
    @Test
    void defaultLogoIsServed() {
        Browser.Response r = browser().get(LOGO);
        assertEquals(200, r.status());
        assertTrue(r.header("Content-Type").orElse("").startsWith("image/svg+xml"), "not SVG: " + r.header("Content-Type"));
        assertTrue(r.body().contains("<svg"), "not an SVG document");
    }

    // @spec WEB-BRAND-014
    @Test
    void bothPathsServeTheFilledPage() {
        Browser b = browser();
        String root = b.get("/").body();
        String index = b.get("/index.html").body();
        assertEquals(root, index);
        assertFalse(root.contains("{{brand."), "unfilled placeholder in the served page");
        assertTrue(root.contains(NAME), "the name is not filled in");
    }

    // @spec WEB-BRAND-015
    @Test
    void logoThatFailsToLoadIsHidden() {
        page.route("**" + LOGO, r -> r.abort());
        page.navigate(url("/"));
        assertThat(page.locator("#logo")).isHidden();
        assertThat(page.locator("h1")).isVisible();
        assertThat(page.locator("#tagline")).isVisible();
    }
}
