package deedleague.support;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * Base for browser tests of the web client: the whole application on a random port, the fake
 * Facebook, and the installed Chrome driven by Playwright.
 *
 * <p>Element contract the page is tested against (ids in index.html):
 * <ul>
 *   <li>state containers {@code #checking}, {@code #signed-in}, {@code #signed-out},
 *       {@code #unavailable}: exactly one is visible;</li>
 *   <li>{@code #display-name}, {@code #picture} (the img), {@code #initials}, {@code #sign-out}
 *       in the signed-in state; {@code #sign-in} in the signed-out state; {@code #try-again} in the
 *       unavailable state;</li>
 *   <li>{@code #message}: the live region holding the outcome and error messages;</li>
 *   <li>{@code main}: the content column; inside it, a {@code header} holding the logo
 *       {@code #logo} (an img), the only {@code h1} (the app name) and {@code #tagline};</li>
 *   <li>{@code .card}: each state container is a card, and so is {@code #needs-javascript}.</li>
 * </ul>
 * Profile pictures in these tests live on {@code https://pictures.test/}, which tests route.
 */
public abstract class UiTest extends AppTest {

    public static final List<String> STATES = List.of("#checking", "#signed-in", "#signed-out", "#unavailable");
    public static final String PICTURE_HOST = "https://pictures.test/";
    /** A 1x1 transparent PNG. */
    public static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    private static Playwright playwright;
    protected static com.microsoft.playwright.Browser chrome;

    protected BrowserContext context;
    protected Page page;
    /** Every request the page made, as "METHOD url". */
    protected final List<String> requests = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void launchChrome() {
        playwright = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        chrome = playwright.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
        PlaywrightAssertions.setDefaultAssertionTimeout(10_000);
    }

    @AfterAll
    static void closeChrome() {
        if (playwright != null) {
            playwright.close();
        }
    }

    @BeforeEach
    void openPage() {
        context = newContext(true);
        page = context.newPage();
        page.setDefaultTimeout(20_000);
        page.onRequest(r -> requests.add(r.method() + " " + r.url()));
    }

    @AfterEach
    void closePage() {
        context.close();
    }

    protected BrowserContext newContext(boolean javaScript) {
        return chrome.newContext(new com.microsoft.playwright.Browser.NewContextOptions().setJavaScriptEnabled(javaScript));
    }

    protected String url(String path) {
        return "http://localhost:" + port() + path;
    }

    /** A person whose picture lives on the routed test picture host. */
    protected static FakeFacebook.Person personWithPicture(String name) {
        return new FakeFacebook.Person(newPerson(name).id(), name, PICTURE_HOST + UUID.randomUUID() + ".png");
    }

    /** Serves every test picture as a tiny PNG. */
    protected void servePictures() {
        page.route(PICTURE_HOST + "**", r -> r.fulfill(new Route.FulfillOptions().setStatus(200).setContentType("image/png").setBodyBytes(PNG)));
    }

    /** Signs in through the real flow: the sign-in path, the fake Facebook dialog, and back to "/". */
    protected void signInInPage(FakeFacebook.Person person) {
        facebook.approveNextDialog(person);
        page.navigate(url("/oauth2/authorization/facebook"));
        page.waitForURL(url("/"));
        assertThat(page.locator("#signed-in")).isVisible();
    }

    /** Answers GET /api/me with the given status and body instead of the application. */
    protected void routeMe(int status, String body) {
        page.route("**/api/me", r -> r.fulfill(new Route.FulfillOptions().setStatus(status)
                .setContentType("application/json").setBody(body)));
    }

    protected void assertOnlyState(String visible) {
        for (String state : STATES) {
            Locator l = page.locator(state);
            if (state.equals(visible)) {
                assertThat(l).isVisible();
            } else {
                assertThat(l).isHidden();
            }
        }
    }

    protected long count(String methodAndPathSuffix) {
        return requests.stream().filter(r -> r.endsWith(methodAndPathSuffix.substring(methodAndPathSuffix.indexOf(' ') + 1))
                && r.startsWith(methodAndPathSuffix.substring(0, methodAndPathSuffix.indexOf(' ')))).count();
    }
}
