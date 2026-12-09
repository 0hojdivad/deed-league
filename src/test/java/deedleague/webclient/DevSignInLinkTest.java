package deedleague.webclient;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Route;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The web client's link to the development sign-in. The test application never offers the
 * development sign-in, so the tests add its tag to the served page themselves, as a development run
 * would (ACCT-DEV-010).
 */
class DevSignInLinkTest extends UiTest {

    static final String META = "<meta name=\"deedleague-dev-sign-in\" content=\"/dev/sign-in\">";

    /** Serves every page with the development sign-in tag added before {@code </head>}. */
    private void addTag() {
        page.route(r -> r.startsWith(url("/")) && !r.contains("/api/") && !r.matches(".*\\.(js|css|svg|woff2|png|ico)(\\?.*)?$"),
                route -> {
                    if (!"document".equals(route.request().resourceType())) {
                        route.resume();
                        return;
                    }
                    APIResponse original = route.fetch();
                    route.fulfill(new Route.FulfillOptions().setResponse(original)
                            .setBody(original.text().replace("</head>", META + "</head>")));
                });
    }

    private static void assertBelow(Locator lower, Locator upper) {
        double l = lower.boundingBox().y;
        double u = upper.boundingBox().y;
        assertTrue(l > u, "the test person link is not under Sign in with Facebook");
    }

    // @spec ACCT-DEV-011
    @Test
    void signedOutViewOffersTheLinkWhenTheTagIsPresent() {
        addTag();
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        Locator link = page.locator("#dev-sign-in-link");
        assertThat(link).isVisible();
        assertThat(link).hasText("Sign in as a test person");
        assertThat(link).hasAttribute("href", "/dev/sign-in");
        assertBelow(link, page.locator("#sign-in"));
    }

    // @spec ACCT-DEV-011
    @Test
    void noLinkWithoutTheTag() {
        page.navigate(url("/"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#dev-sign-in-link")).isHidden();
    }

    // @spec ACCT-DEV-011
    @Test
    void invitationPageOffersTheLinkKeepingTheReturnPage() {
        String token = token(inviteLink(member("Dev Link Host")));
        addTag();
        page.navigate(url("/join/" + token));
        assertThat(page.locator("#invitation-sign-in")).isVisible();
        Locator link = page.locator("#invitation-dev-sign-in");
        assertThat(link).isVisible();
        assertThat(link).hasText("Sign in as a test person");
        assertEquals("/dev/sign-in?return=/join/" + token, URLDecoder.decode(link.getAttribute("href"), StandardCharsets.UTF_8));
        assertBelow(link, page.locator("#invitation-sign-in"));
    }

    // @spec ACCT-DEV-011
    @Test
    void invitationPageHasNoLinkWithoutTheTag() {
        String token = token(inviteLink(member("No Dev Link Host")));
        page.navigate(url("/join/" + token));
        assertThat(page.locator("#invitation-sign-in")).isVisible();
        assertThat(page.locator("#invitation-dev-sign-in")).isHidden();
    }
}
