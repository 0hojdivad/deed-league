package deedleague.friends;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import deedleague.support.Browser;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invitation page at /join/&lt;token&gt;, in the browser. */
class InvitationPageTest extends UiTest {

    @Autowired
    DeedInvitations deedInvitations;

    private String personalToken(Member host) {
        return token(inviteLink(host));
    }

    // @spec FRND-PAGE-001
    @Test
    void signedOutVisitorSeesWhoInvitedThemAndCanSignIn() {
        Member host = member("Invitation Host");
        String token = personalToken(host);
        page.navigate(url("/join/" + token));
        assertThat(page.locator("#invitation")).isVisible();
        assertThat(page.locator("#inviter-name")).hasText("Invitation Host");
        assertThat(page.locator("#invitation-title")).hasText("Invitation Host wants to keep score of good deeds with you");
        assertThat(page.locator("#invitation-message")).containsText("Join Invitation Host on DeedLeague");
        assertThat(page.locator("#invitation-sign-in")).isVisible();
        assertThat(page.locator("#invitation-sign-in")).hasText("Sign in with Facebook to accept");
        String href = URLDecoder.decode(page.locator("#invitation-sign-in").getAttribute("href"), StandardCharsets.UTF_8);
        assertEquals("/oauth2/authorization/facebook?return=/join/" + token, href);
        assertThat(page.locator("#accept")).isHidden();
    }

    // @spec FRND-PAGE-002, FRND-PAGE-004
    @Test
    void signingInFromTheInvitationComesBackToIt() {
        Member host = member("Return Host");
        String token = deedInvitations.invite(deeds.deed(true, 25, "Fixed the boiler"), host.id());
        page.navigate(url("/join/" + token));
        assertThat(page.locator("#invitation-sign-in")).isVisible();
        facebook.approveNextDialog(newPerson("Returning Guest"));
        page.locator("#invitation-sign-in").click();
        page.waitForURL(url("/join/" + token));
        assertThat(page.locator("#accept")).isVisible();
        assertThat(page.locator("#no-thanks")).isVisible();
        assertThat(page.locator("#inviter-name")).hasText("Return Host");
        assertThat(page.locator("#deed-description")).hasText("Fixed the boiler");
        assertThat(page.locator("#invitation-title")).hasText("Return Host did you a good deed worth 25 points");
    }

    // @spec FRND-PAGE-005
    @Test
    void acceptingSaysTheyAreNowFriends() {
        Member host = member("Accept Host");
        Member guest = member("Accept Guest");
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + personalToken(host)));
        page.locator("#accept").click();
        assertThat(page.locator("#invitation-done")).hasText("You and Accept Host are now friends.");
        assertTrue(friendIds(guest).contains(host.id()));
    }

    // @spec FRND-PAGE-006
    @Test
    void noThanksGoesHomeAndLeavesTheInvitation() {
        Member host = member("Declined Host");
        Member guest = member("Hesitant Guest");
        String token = deedInvitations.invite(deeds.deed(false, 5, "Not sure"), host.id());
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + token));
        page.locator("#no-thanks").click();
        page.waitForURL(url("/"));
        assertEquals(200, browser().get("/api/invitations/" + token).status(), "No thanks changed the invitation");
        assertTrue(!friendIds(guest).contains(host.id()));
    }

    // @spec FRND-PAGE-007
    @Test
    void ownLinkOffersSharing() {
        Member host = member("Own Link Host");
        signInInPage(host.facebook());
        page.navigate(url("/join/" + personalToken(host)));
        assertThat(page.locator("#invitation-own")).containsText("This is your own invitation link.");
        assertThat(page.locator("#invitation .copy-link")).isVisible();
        assertThat(page.locator("#accept")).isHidden();
    }

    // @spec FRND-PAGE-008
    @Test
    void friendsLinkSaysAlreadyFriends() {
        Member host = member("Known Host");
        Member guest = member("Known Guest");
        befriend(host, guest);
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + personalToken(host)));
        assertThat(page.locator("#invitation-friends")).hasText("You and Known Host are already friends.");
        assertThat(page.locator("#accept")).isHidden();
    }

    // @spec FRND-PAGE-009
    @Test
    void deadLinkSaysItNoLongerWorks() {
        Member host = member("Gone Host");
        String old = personalToken(host);
        host.http().sendWithCsrf("POST", "/api/invite-link/reset", null);
        for (String token : List.of(old, "rubbish")) {
            page.navigate(url("/join/" + token));
            assertThat(page.locator("#invitation-gone")).hasText("This link no longer works. Ask the person who sent it for a new one.");
            assertThat(page.locator("#inviter-name")).isHidden();
        }
    }

    // @spec FRND-PAGE-010
    @Test
    void failedSignInMessageShowsOnTheInvitation() {
        Member host = member("Failure Host");
        String token = personalToken(host);
        page.navigate(url("/join/" + token + "?signin=failed"));
        assertThat(page.locator("#message")).hasText("Sign-in with Facebook didn't complete. Please try again.");
        page.waitForURL(url("/join/" + token));
        assertThat(page.locator("#invitation-sign-in")).isVisible();
    }

    // @spec FRND-MSG-007
    @Test
    void shareUsesTheShareSheet() {
        Member host = member("Sharer");
        String link = inviteLink(host);
        page.addInitScript("navigator.share = (data) => { window.__shared = data; return Promise.resolve(); };");
        signInInPage(host.facebook());
        page.navigate(url("/join/" + token(link)));
        page.locator("#invitation .share-link").click();
        page.waitForCondition(() -> page.evaluate("() => window.__shared !== undefined").equals(true));
        assertEquals(link, page.evaluate("() => window.__shared.url"));
        assertTrue(((String) page.evaluate("() => window.__shared.text")).contains("Join Sharer on DeedLeague"));
    }

    // @spec FRND-MSG-007
    @Test
    void withoutAShareSheetCopyLinkCopies() {
        Member host = member("Copier");
        String link = inviteLink(host);
        try (BrowserContext ctx = chrome.newContext()) {
            ctx.grantPermissions(List.of("clipboard-read", "clipboard-write"));
            ctx.addInitScript("delete Navigator.prototype.share;");
            Page p = ctx.newPage();
            facebook.approveNextDialog(host.facebook());
            p.navigate(url("/oauth2/authorization/facebook"));
            p.waitForURL(url("/"));
            p.navigate(url("/join/" + token(link)));
            assertThat(p.locator("#invitation .share-link")).isHidden();
            p.locator("#invitation .copy-link").click();
            p.waitForCondition(() -> link.equals(p.evaluate("() => navigator.clipboard.readText()")));
        }
    }

    // @spec FRND-INV-001
    @Test
    void pageWorksWithAnyToken() {
        page.navigate(url("/join/" + "%3Cb%3Ex"));
        assertThat(page.locator("#invitation-gone")).isVisible();
        assertThat(page.locator("b")).hasCount(0);
        Browser.Response r = browser().get("/join/abc");
        assertEquals(200, r.status());
        assertTrue(Pattern.compile("<title>DeedLeague</title>").matcher(r.body()).find());
        assertEquals("invitation_gone", Json.object(browser().get("/api/invitations/abc").body()).get("error"));
    }
}
