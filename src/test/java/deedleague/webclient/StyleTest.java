package deedleague.webclient;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.options.ColorScheme;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page's visual style, checked through computed styles under the default branding. */
class StyleTest extends UiTest {

    private static String style(Locator l, String property) {
        return (String) l.evaluate("(e, p) => getComputedStyle(e).getPropertyValue(p)", property);
    }

    private String brandVariable(String name) {
        return ((String) page.evaluate("n => getComputedStyle(document.documentElement).getPropertyValue(n)", name)).strip();
    }

    /** "#RRGGBB" as the browser writes it in computed styles. */
    private static String rgb(String hex) {
        int v = Integer.parseInt(hex.substring(1), 16);
        return "rgb(" + (v >> 16 & 255) + ", " + (v >> 8 & 255) + ", " + (v & 255) + ")";
    }

    /** The channels (and alpha, 1 when absent) of a computed rgb()/rgba() colour. */
    private static double[] channels(String colour) {
        Matcher m = Pattern.compile("rgba?\\(([\\d.]+),\\s*([\\d.]+),\\s*([\\d.]+)(?:,\\s*([\\d.]+))?\\)").matcher(colour);
        assertTrue(m.find(), "not an rgb colour: " + colour);
        return new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)),
                m.group(4) == null ? 1 : Double.parseDouble(m.group(4))};
    }

    // @spec WEB-STYLE-001
    @Test
    void doesNotScrollSidewaysAtPhoneWidth() {
        page.setViewportSize(375, 800);
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        assertEquals(true, page.evaluate("() => document.documentElement.scrollWidth <= document.documentElement.clientWidth"));
    }

    // @spec WEB-STYLE-002
    @Test
    void wideScreensGetACentredColumn() {
        page.setViewportSize(1280, 800);
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        BoundingBox main = page.locator("main").boundingBox();
        assertTrue(main.width <= 480.5, "column is " + main.width + "px wide");
        double left = main.x;
        double right = 1280 - (main.x + main.width);
        assertEquals(left, right, 1.0, "column is not centred");
    }

    // @spec WEB-STYLE-003
    @Test
    void backgroundIsADarkenedGradientThroughTheBrandColours() {
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        Locator body = page.locator("body");
        String image = style(body, "background-image");
        int dark = image.indexOf("rgba(0, 0, 0,");
        int primary = image.indexOf(rgb(brandVariable("--brand-primary")));
        int accent = image.indexOf(rgb(brandVariable("--brand-accent")));
        int secondary = image.indexOf(rgb(brandVariable("--brand-secondary")));
        assertTrue(dark >= 0 && dark < primary && primary < accent && accent < secondary,
                "expected a darkening layer over a primary → accent → secondary gradient: " + image);
        BoundingBox box = body.boundingBox();
        double viewport = ((Number) page.evaluate("() => window.innerHeight")).doubleValue();
        assertTrue(box.height >= viewport - 0.5 || "fixed".equals(style(body, "background-attachment")),
                "the background does not fill the viewport");
    }

    // @spec WEB-STYLE-004
    @Test
    void headerIsAboveTheCardInEveryState() {
        List<Route> held = new ArrayList<>();
        page.route("**/api/me", held::add);
        page.navigate(url("/"));
        assertHeaderAbove("#checking");
        page.waitForCondition(() -> !held.isEmpty());
        held.forEach(r -> r.fulfill(new Route.FulfillOptions().setStatus(503).setBody("{}")));
        assertHeaderAbove("#unavailable");

        page.unroute("**/api/me");
        page.navigate(url("/"));
        assertHeaderAbove("#signed-out");

        signInInPage(newPerson("Header Check"));
        assertHeaderAbove("#signed-in");
    }

    private void assertHeaderAbove(String state) {
        assertThat(page.locator(state)).isVisible();
        assertThat(page.locator("header")).isVisible();
        assertTrue(page.locator(state).evaluate("e => e.classList.contains('card')").equals(true), state + " is not a card");
        BoundingBox header = page.locator("header").boundingBox();
        BoundingBox card = page.locator(state).boundingBox();
        assertTrue(header.y + header.height <= card.y + 0.5, "header is not above " + state);
        assertEquals(1, page.locator("header #logo").count());
        assertEquals(1, page.locator("header h1").count());
        assertEquals(1, page.locator("header #tagline").count());
    }

    // @spec WEB-STYLE-004
    @Test
    void withJavaScriptOffTheHeaderIsAboveTheMessageCard() {
        try (BrowserContext noScript = newContext(false)) {
            Page p = noScript.newPage();
            p.navigate(url("/"));
            assertThat(p.locator("header")).isVisible();
            Locator message = p.locator("#needs-javascript");
            assertThat(message).isVisible();
            assertEquals(true, message.evaluate("e => e.closest('.card') !== null"), "the message is not on a card");
            assertTrue(p.locator("header").boundingBox().y + p.locator("header").boundingBox().height
                    <= message.boundingBox().y + 0.5, "header is not above the message");
        }
    }

    // @spec WEB-STYLE-005
    @Test
    void cardIsDarkFrostedGlass() {
        page.navigate(url("/"));
        Locator card = page.locator("#signed-out");
        assertThat(card).isVisible();
        double[] bg = channels(style(card, "background-color"));
        assertTrue(bg[3] > 0 && bg[3] < 1, "card background is not translucent: " + style(card, "background-color"));
        assertTrue(bg[0] < 80 && bg[1] < 80 && bg[2] < 80, "card background is not dark: " + style(card, "background-color"));
        assertTrue(Double.parseDouble(style(card, "border-top-left-radius").replace("px", "")) > 0, "card corners are not rounded");
        String blur = style(card, "backdrop-filter");
        assertTrue(blur.contains("blur("), "card has no backdrop blur: " + blur);
        double[] text = channels(style(card, "color"));
        assertTrue(text[0] >= 230 && text[1] >= 230 && text[2] >= 230, "card text is not near-white: " + style(card, "color"));
    }

    // @spec WEB-STYLE-006
    @Test
    void cardIsNearlyOpaqueWithoutBackdropBlur() {
        page.navigate(url("/"));
        assertThat(page.locator("#signed-out")).isVisible();
        Object alpha = page.evaluate("""
                () => {
                  for (const sheet of document.styleSheets) {
                    for (const rule of sheet.cssRules) {
                      if (rule instanceof CSSSupportsRule && rule.conditionText.includes('not')
                          && rule.conditionText.includes('backdrop-filter')) {
                        for (const inner of rule.cssRules) {
                          if (inner.selectorText && inner.selectorText.split(',').map(s => s.trim()).includes('.card')) {
                            const probe = document.createElement('div');
                            probe.style.backgroundColor = inner.style.backgroundColor;
                            document.body.append(probe);
                            const c = getComputedStyle(probe).backgroundColor;
                            probe.remove();
                            const m = c.match(/rgba?\\(([^)]*)\\)/)[1].split(',');
                            return m.length === 4 ? parseFloat(m[3]) : 1;
                          }
                        }
                      }
                    }
                  }
                  return null;
                }""");
        assertNotEquals(null, alpha, "no .card rule for browsers without backdrop-filter");
        assertTrue(((Number) alpha).doubleValue() >= 0.9, "card is only " + alpha + " opaque without backdrop blur");
    }

    // @spec WEB-STYLE-007
    @Test
    void headingsUseAntonInCapitalsAndBodyTheSystemFont() {
        page.navigate(url("/"));
        assertThat(page.locator("h1")).isVisible();
        Locator h1 = page.locator("h1");
        assertEquals("Anton, Impact, \"Arial Narrow Bold\", sans-serif", style(h1, "font-family"));
        assertEquals("uppercase", style(h1, "text-transform"));
        assertTrue(style(page.locator("body"), "font-family").contains("system-ui"),
                "body text is not in the system font: " + style(page.locator("body"), "font-family"));
        assertEquals(true, page.evaluate("() => document.fonts.ready.then(() => document.fonts.check('16px Anton'))"),
                "Anton did not load");
    }

    // @spec WEB-STYLE-008
    @Test
    void antonIsDeclaredWithSwap() {
        page.navigate(url("/"));
        assertThat(page.locator("h1")).isVisible();
        Object display = page.evaluate("""
                () => {
                  for (const sheet of document.styleSheets) {
                    for (const rule of sheet.cssRules) {
                      if (rule instanceof CSSFontFaceRule && rule.style.getPropertyValue('font-family').replaceAll(/["']/g, '') === 'Anton') {
                        return rule.style.getPropertyValue('font-display');
                      }
                    }
                  }
                  return null;
                }""");
        assertEquals("swap", display);
    }

    // @spec WEB-STYLE-009
    @Test
    void controlsAreLargeFullWidthAndInTheSecondaryColour() {
        page.setViewportSize(375, 800);
        page.navigate(url("/"));
        assertControl("#sign-in", "#signed-out");

        routeMe(503, "{}");
        page.navigate(url("/"));
        assertControl("#try-again", "#unavailable");

        page.unroute("**/api/me");
        signInInPage(newPerson("Big Buttons"));
        assertControl("#sign-out", "#signed-in");
    }

    private void assertControl(String control, String card) {
        Locator c = page.locator(control);
        assertThat(c).isVisible();
        BoundingBox box = c.boundingBox();
        assertTrue(box.height >= 44, control + " is " + box.height + "px tall");
        double contentWidth = ((Number) page.locator(card).evaluate(
                "e => { const s = getComputedStyle(e); return e.clientWidth - parseFloat(s.paddingLeft) - parseFloat(s.paddingRight); }"))
                .doubleValue();
        assertEquals(contentWidth, box.width, 1.0, control + " does not span the card");
        assertEquals(rgb(brandVariable("--brand-secondary")), style(c, "background-color"), control + " background");
        assertEquals(rgb(brandVariable("--brand-secondary-ink")), style(c, "color"), control + " text colour");
    }

    // @spec WEB-STYLE-010
    @Test
    void pictureAndInitialsAreCircles() {
        servePictures();
        signInInPage(personWithPicture("Round Face"));
        assertThat(page.locator("#picture")).isVisible();
        assertEquals("50%", style(page.locator("#picture"), "border-top-left-radius"));

        page.unroute(PICTURE_HOST + "**");
        page.route(PICTURE_HOST + "**", Route::abort);
        page.reload();
        assertThat(page.locator("#initials")).isVisible();
        Locator initials = page.locator("#initials");
        assertEquals("50%", style(initials, "border-top-left-radius"));
        assertEquals(rgb(brandVariable("--brand-accent")), style(initials, "background-color"));
        assertEquals(rgb(brandVariable("--brand-accent-ink")), style(initials, "color"));
    }

    // @spec WEB-STYLE-011
    @Test
    void keyboardFocusShowsAnOutline() {
        page.navigate(url("/"));
        assertThat(page.locator("#sign-in")).isVisible();
        for (int i = 0; i < 10 && !Boolean.TRUE.equals(page.evaluate("() => document.activeElement?.id === 'sign-in'")); i++) {
            page.keyboard().press("Tab");
        }
        Locator link = page.locator("#sign-in");
        assertEquals(true, page.evaluate("() => document.activeElement?.id === 'sign-in'"), "Tab never reached the sign-in link");
        assertNotEquals("none", style(link, "outline-style"));
        assertTrue(Double.parseDouble(style(link, "outline-width").replace("px", "")) >= 2,
                "outline is " + style(link, "outline-width"));
    }

    // @spec WEB-STYLE-012
    @Test
    void looksTheSameInLightAndDarkSchemes() {
        String light = snapshot(ColorScheme.LIGHT);
        String dark = snapshot(ColorScheme.DARK);
        assertEquals(light, dark);
    }

    private String snapshot(ColorScheme scheme) {
        page.emulateMedia(new Page.EmulateMediaOptions().setColorScheme(scheme));
        page.navigate(url("/"));
        assertThat(page.locator("#sign-in")).isVisible();
        return (String) page.evaluate("""
                () => ['body', 'h1', '#tagline', '#signed-out', '#sign-in'].map(sel => {
                  const s = getComputedStyle(document.querySelector(sel));
                  return [sel, s.color, s.backgroundColor, s.backgroundImage, s.colorScheme].join('|');
                }).join('\\n')""");
    }

    // @spec WEB-STYLE-013
    @Test
    void logoSitsInA48PixelBoxOr96OnTheLandingView() {
        page.setViewportSize(375, 800);
        page.navigate(url("/"));
        assertThat(page.locator("#logo")).isVisible();
        assertEquals(96, page.locator("#logo").boundingBox().height, 0.5, "landing view");
        signInInPage(newPerson("Logo Box"));
        BoundingBox logo = page.locator("#logo").boundingBox();
        assertEquals(48, logo.height, 0.5, "compact header");
        assertTrue(logo.width <= page.locator("main").boundingBox().width + 0.5);
        assertEquals("contain", style(page.locator("#logo"), "object-fit"));
    }
}
