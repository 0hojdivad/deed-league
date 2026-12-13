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
 *   <li>{@code .card}: each state container is a card, and so is {@code #needs-javascript};</li>
 *   <li>the header's {@code h1} holds a link to {@code /}; the signed-in home view has
 *       {@code #friends-link};</li>
 *   <li>invitation view {@code #invitation}: {@code #inviter-name}, {@code #invitation-title},
 *       {@code #invitation-message}, {@code #deed-description}, {@code #invitation-sign-in} (a),
 *       {@code #accept}, {@code #no-thanks}, {@code #invitation-done}, {@code #invitation-own},
 *       {@code #invitation-friends}, {@code #invitation-gone};</li>
 *   <li>friends view {@code #friends}: lists {@code #friend-list}, {@code #incoming},
 *       {@code #outgoing}, {@code #suggestions} of {@code li} items with {@code data-user-id} (or
 *       {@code data-request-id} for requests) and buttons {@code .remove}, {@code .accept},
 *       {@code .decline}, {@code .cancel}, {@code .add}, {@code .dismiss}; {@code #invite-link}
 *       (the link as text), {@code #reset-link}, {@code #find-facebook} (a);</li>
 *   <li>{@code .share-link} and {@code .copy-link}: share and copy buttons, in the friends view and
 *       on one's own invitation;</li>
 *   <li>in the friends view, each friend's {@code li} has a {@code .balance} with the balance text;</li>
 *   <li>the signed-in home view has {@code #deeds-link}; deeds view {@code #deeds}: the form
 *       {@code #record-deed} with {@code #deed-with} (a select: friends' IDs, and {@code invitee}),
 *       {@code #invitee-name}, radios {@code input[name=who]} valued {@code me} and {@code them},
 *       {@code #new-description}, {@code #new-points}, {@code #new-day}, {@code #record}, and a
 *       {@code .points-guide}; {@code #new-invite} showing {@code #new-invite-link} with
 *       {@code .share-link} and {@code .copy-link}; lists {@code #waiting-on-me},
 *       {@code #waiting-on-them} and {@code #deed-history} of {@code li[data-deed-id]} with buttons
 *       {@code .confirm}, {@code .decline}, {@code .change-points} (which opens
 *       {@code .points-input}, {@code .save-points} and a {@code .points-guide} in the item),
 *       {@code .agree}, {@code .refuse}, {@code .withdraw}, {@code .ask-remove},
 *       {@code .cancel-removal}, and for invitee deeds {@code .invite-link} text with
 *       {@code .share-link} and {@code .copy-link};</li>
 *   <li>development sign-in links (shown only while the page carries the development sign-in tag):
 *       {@code #dev-sign-in-link} (a) in the signed-out state, {@code #invitation-dev-sign-in} (a) in
 *       the invitation view;</li>
 *   <li>the signed-in home view has {@code #groups-link}; groups view {@code #groups}: lists
 *       {@code #group-list} of {@code li[data-group-id]} each holding an {@code a} to the group,
 *       {@code #group-invitations} of {@code li[data-invitation-id]} with {@code .accept} and
 *       {@code .decline}, {@code #spouse-proposals} of {@code li[data-proposal-id]} with {@code .accept},
 *       {@code .decline} and {@code .cancel}; {@code #new-group-name} and {@code #create-group}; the form
 *       {@code #propose-spouse} with {@code #spouse-friend} (a select of friends' IDs) and
 *       {@code #propose};</li>
 *   <li>group view {@code #group}: {@code #group-name}; range buttons {@code .range} with
 *       {@code data-range} {@code all}, {@code year}, {@code month}, {@code week} and
 *       {@code aria-pressed}; {@code #leaderboard} of {@code li[data-user-id]} holding {@code .rank},
 *       an {@code img}, {@code .name}, {@code .points}, {@code .deeds}; {@code #members} of
 *       {@code li[data-user-id]} with {@code .remove} (owner only); {@code #invite-friend} (a select of
 *       friends' IDs) and {@code #send-invite}; {@code #group-suggestions} of {@code li[data-user-id]}
 *       with {@code .invite} and {@code .dismiss}; {@code #leave-group}; for the owner
 *       {@code #rename-group} (opening {@code #rename-input} and {@code #save-name}), {@code #group-link}
 *       (the link as text) with {@code .share-link} and {@code .copy-link}, and
 *       {@code #reset-group-link}; for a spouse group {@code #spouse-view} holding {@code #partners},
 *       {@code #spouse-balance} and a {@code .points-guide}; {@code #group-not-found} holding an
 *       {@code a} to {@code /groups};</li>
 *   <li>invitation view, for a group link: {@code #invitation-group-name}, {@code #join}, and
 *       {@code #invitation-member} (holding an {@code a} to the group) for a member;</li>
 *   <li>dashboard {@code #dashboard} in the signed-in state, after the links: {@code #dash-range}
 *       holding buttons {@code .dash-range} with {@code data-range} {@code all}, {@code year},
 *       {@code month}, {@code week} and {@code aria-pressed}; {@code #totals} holding
 *       {@code #points-donut} and {@code #deeds-donut}; {@code #spouse-section} holding
 *       {@code #spouse-name}, {@code #spouse-donut}, {@code #spouse-balance-text}, the line
 *       {@code #balance-line} (an {@code svg} with {@code polyline.balance}, {@code line.zero},
 *       {@code .first-day}, {@code .last-day}) and {@code #line-empty}; {@code #dash-groups-section}
 *       holding the list {@code #dash-groups} of {@code li[data-group-id]} with {@code a.group-link},
 *       {@code .board-row[data-user-id]} rows (holding {@code .rank}, an {@code img}, {@code .name},
 *       {@code .points}) and a {@code .gap} before the person's own row, and {@code #no-dash-groups}
 *       (holding an {@code a}). Each donut holds an {@code svg} with {@code circle.given} and
 *       {@code circle.received} (a {@code pathLength} of 100 and a {@code stroke-dasharray} starting
 *       with the arc's share) and a {@code .donut-label}; then {@code #achievements-section} holding
 *       {@code #achievements-heading}, the list {@code #achievements} of {@code li[data-key]} (class
 *       {@code locked} when not earned) holding {@code .emoji}, {@code .name}, {@code .description},
 *       {@code .earned}, {@code .new} and {@code .progress}, and {@code #achievements-error}.</li>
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
