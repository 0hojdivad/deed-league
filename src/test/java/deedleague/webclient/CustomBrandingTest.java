package deedleague.webclient;

import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.BoundingBox;
import deedleague.support.UiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The page under a configured brand: a 40-character name with no spaces that contains markup and
 * quotes, a padded tagline containing markup and placeholder text, colours whose inks differ, and a
 * very wide logo on another site.
 */
class CustomBrandingTest extends UiTest {

    static final String NAME = "<i>Kind</i>&\"Co\"KindnessChampionsLeague!";
    static final String TAGLINE = "{{brand.name}} & <b>friends</b>";
    static final String LOGO_HOST = "https://logos.test/";
    static final String LOGO = LOGO_HOST + "wide.svg";
    static final String WIDE_SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1000\" height=\"10\">"
            + "<rect width=\"1000\" height=\"10\" fill=\"#f80\"/></svg>";

    @DynamicPropertySource
    static void brand(DynamicPropertyRegistry registry) {
        registry.add("BRAND_NAME", () -> NAME);
        registry.add("BRAND_TAGLINE", () -> "   " + TAGLINE + "  ");
        registry.add("BRAND_COLOUR_PRIMARY", () -> "#FFFFFF");
        registry.add("BRAND_COLOUR_SECONDARY", () -> "#000000");
        registry.add("BRAND_COLOUR_ACCENT", () -> "#757575");
        registry.add("BRAND_LOGO_URL", () -> LOGO);
    }

    @BeforeEach
    void serveLogo() {
        page.route(LOGO_HOST + "**", r -> r.fulfill(new Route.FulfillOptions().setStatus(200)
                .setContentType("image/svg+xml").setBody(WIDE_SVG)));
    }

    // @spec WEB-BRAND-001, WEB-BRAND-002, WEB-BRAND-005, WEB-BRAND-006, WEB-BRAND-008
    @Test
    void configuredTextIsShownLiterallyAndTrimmed() {
        page.navigate(url("/"));
        assertThat(page).hasTitle(NAME);
        assertEquals(NAME, page.locator("h1").textContent());
        assertEquals(TAGLINE, page.locator("#tagline").textContent());
        assertThat(page.locator("header i, header b")).hasCount(0);
    }

    // @spec WEB-BRAND-007
    @Test
    void configuredLogoIsShownAndIsTheIcon() {
        page.navigate(url("/"));
        assertEquals(LOGO, page.locator("#logo").getAttribute("src"));
        assertEquals(LOGO, page.locator("link[rel=icon]").getAttribute("href"));
        assertThat(page.locator("#logo")).isVisible();
    }

    // @spec WEB-BRAND-010, WEB-BRAND-011, WEB-BRAND-012
    @Test
    void configuredColoursAndInks() {
        String css = browser().get("/brand.css").body().replaceAll("\\s+", "").toLowerCase();
        for (String d : List.of("--brand-primary:#ffffff;", "--brand-secondary:#000000;", "--brand-accent:#757575;",
                "--brand-primary-ink:#000000;", "--brand-secondary-ink:#ffffff;", "--brand-accent-ink:#ffffff;")) {
            assertTrue(css.contains(d), "missing " + d + " in " + css);
        }
        String html = browser().get("/").body();
        assertTrue(Pattern.compile("<meta\\s+name=\"theme-color\"\\s+content=\"#FFFFFF\"", Pattern.CASE_INSENSITIVE).matcher(html).find(),
                "no theme-color #FFFFFF in the served page");
    }

    // @spec WEB-PAGE-004
    @Test
    void onlyTheConfiguredLogoComesFromAnotherSite() {
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        List<String> foreign = requests.stream()
                .map(r -> r.substring(r.indexOf(' ') + 1))
                .filter(u -> !u.startsWith(url("")))
                .toList();
        assertEquals(List.of(LOGO), foreign.stream().distinct().toList());
    }

    // @spec WEB-STYLE-001
    @Test
    void longUnbrokenNameDoesNotScrollSideways() {
        page.setViewportSize(375, 800);
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        Object fits = page.evaluate("() => document.documentElement.scrollWidth <= document.documentElement.clientWidth");
        assertEquals(true, fits, "the page scrolls sideways at 375px");
    }

    // @spec WEB-STYLE-009
    @Test
    void controlsUseTheSecondaryColourAndItsInk() {
        page.navigate(url("/"));
        assertThat(page.locator("#sign-in")).isVisible();
        assertEquals("rgb(0, 0, 0)", page.locator("#sign-in").evaluate("e => getComputedStyle(e).backgroundColor"));
        assertEquals("rgb(255, 255, 255)", page.locator("#sign-in").evaluate("e => getComputedStyle(e).color"));
    }

    // @spec WEB-STYLE-010
    @Test
    void initialsSitOnTheAccentColourInItsInk() {
        page.route(PICTURE_HOST + "**", Route::abort);
        signInInPage(personWithPicture("Ink Test"));
        assertThat(page.locator("#initials")).isVisible();
        assertEquals("rgb(117, 117, 117)", page.locator("#initials").evaluate("e => getComputedStyle(e).backgroundColor"));
        assertEquals("rgb(255, 255, 255)", page.locator("#initials").evaluate("e => getComputedStyle(e).color"));
    }

    // @spec WEB-STYLE-013
    @Test
    void wideLogoFitsInsideItsBox() {
        page.setViewportSize(375, 800);
        page.navigate(url("/"));
        assertThat(page.locator("#logo")).isVisible();
        BoundingBox logo = page.locator("#logo").boundingBox();
        BoundingBox column = page.locator("main").boundingBox();
        assertEquals(96, logo.height, 0.5, "logo box height on the landing view");
        assertTrue(logo.width <= column.width + 0.5, "logo box " + logo.width + "px is wider than the column " + column.width + "px");
        assertEquals("contain", page.locator("#logo").evaluate("e => getComputedStyle(e).objectFit"));
    }
}
