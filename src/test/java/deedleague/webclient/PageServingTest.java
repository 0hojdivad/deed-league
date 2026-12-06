package deedleague.webclient;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import deedleague.support.Browser;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the application serves the page, and what the page loads. */
class PageServingTest extends UiTest {

    static final Path INDEX = Path.of("src/main/resources/static/index.html");

    private String index() throws IOException {
        assertTrue(Files.exists(INDEX), "missing file: " + INDEX);
        return Files.readString(INDEX, StandardCharsets.UTF_8);
    }

    // @spec WEB-PAGE-001
    @Test
    void rootServesIndexHtml() throws IOException {
        Browser.Response r = browser().get("/");
        assertEquals(200, r.status());
        assertTrue(r.header("Content-Type").orElse("").startsWith("text/html"), "not HTML: " + r.header("Content-Type"));
        // The served page is index.html with its branding placeholders filled in.
        String body = r.body().replace("\r\n", "\n");
        for (String line : index().replace("\r\n", "\n").split("\n")) {
            if (!line.contains("{{brand.")) {
                assertTrue(body.contains(line), "served page is missing a line of index.html: " + line);
            }
        }
    }

    // @spec WEB-PAGE-002
    @Test
    void pageAndScriptAreRevalidated() {
        Browser b = browser();
        for (String path : List.of("/", "/index.html", "/app.js", "/styles.css", "/brand.css")) {
            Browser.Response r = b.get(path);
            assertEquals(200, r.status(), path);
            assertEquals("no-cache", r.header("Cache-Control").orElse("").strip(), path + " Cache-Control");
        }
    }

    // @spec WEB-PAGE-003
    @Test
    void viewportIsSetForPhones() throws IOException {
        Matcher m = Pattern.compile("<meta\\s+name=\"viewport\"\\s+content=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE).matcher(index());
        assertTrue(m.find(), "no viewport meta tag");
        String content = m.group(1).replace(" ", "");
        assertTrue(content.contains("width=device-width") && content.contains("initial-scale=1"), "viewport: " + m.group(1));
    }

    // @spec WEB-PAGE-004
    @Test
    void fetchesNothingFromOtherOriginsButThePicture() {
        servePictures();
        signInInPage(personWithPicture("Origin Tester"));
        page.reload();
        assertThat(page.locator("#signed-in")).isVisible();
        String origin = url("");
        List<String> foreign = requests.stream()
                .map(r -> r.substring(r.indexOf(' ') + 1))
                .filter(u -> !u.startsWith(origin) && !u.startsWith(PICTURE_HOST))
                // the sign-in navigation passes through the (fake) Facebook dialog: navigation, not a fetch
                .filter(u -> !URI.create(u).getPath().endsWith("/dialog/oauth"))
                .toList();
        assertTrue(foreign.isEmpty(), "fetched from other origins: " + foreign);
    }

    // @spec WEB-PAGE-006
    @Test
    void fontIsCachedForAYear() {
        Browser.Response r = browser().get("/fonts/anton.woff2");
        assertEquals(200, r.status());
        assertTrue(r.header("Content-Type").orElse("").startsWith("font/woff2"), "not woff2: " + r.header("Content-Type"));
        assertTrue(Pattern.compile("(^|[,\\s])max-age=31536000($|[,\\s])").matcher(r.header("Cache-Control").orElse("")).find(),
                "Cache-Control: " + r.header("Cache-Control"));
    }

    // @spec WEB-PAGE-007
    @Test
    void fontLicenceIsServed() {
        Browser.Response r = browser().get("/fonts/OFL.txt");
        assertEquals(200, r.status());
        assertTrue(r.body().contains("SIL OPEN FONT LICENSE"), "not the SIL Open Font License");
    }

    // @spec WEB-PAGE-005
    @Test
    void saysItNeedsJavaScriptWhenItIsOff() {
        try (BrowserContext noScript = newContext(false)) {
            Page p = noScript.newPage();
            p.navigate(url("/"));
            assertThat(p.locator("body")).containsText(Pattern.compile("needs JavaScript", Pattern.CASE_INSENSITIVE));
        }
    }
}
