package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A group link's invitation page, in the browser. */
class GroupLinkPageTest extends UiTest {

    private static long group(Member owner, String name) {
        Browser.Response r = owner.http().sendWithCsrf("POST", "/api/groups", "{\"name\":" + quote(name) + "}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private static String linkToken(Member owner, long g) {
        return token((String) Json.object(owner.http().get("/api/groups/" + g + "/invite-link").body()).get("url"));
    }

    private static List<Long> memberIds(Member m, long g) {
        return Json.array(Json.object(m.http().get("/api/groups/" + g).body()).get("members")).stream()
                .map(u -> Json.id(u.get("id"))).toList();
    }

    // @spec GRP-LINK-011
    @Test
    void signedOutVisitorSeesTheGroupAndCanSignIn() {
        Member owner = member("Link Page Owner");
        long g = group(owner, "Sunday Walkers");
        String t = linkToken(owner, g);
        page.navigate(url("/join/" + t));
        assertThat(page.locator("#inviter-name")).hasText("Link Page Owner");
        assertThat(page.locator("#invitation-group-name")).hasText("Sunday Walkers");
        assertThat(page.locator("#invitation-sign-in")).hasText("Sign in with Facebook to join");
        assertEquals("/oauth2/authorization/facebook?return=/join/" + t,
                URLDecoder.decode(page.locator("#invitation-sign-in").getAttribute("href"), StandardCharsets.UTF_8));
        assertThat(page.locator("#join")).isHidden();

        facebook.approveNextDialog(newPerson("Walking Guest"));
        page.locator("#invitation-sign-in").click();
        page.waitForURL(url("/join/" + t));
        assertThat(page.locator("#join")).isVisible();
    }

    // @spec GRP-LINK-012
    @Test
    void joiningTakesThemToTheGroup() {
        Member owner = member("Joined Page Owner");
        Member guest = member("Joining Page Guest");
        long g = group(owner, "Joinable");
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + linkToken(owner, g)));
        assertThat(page.locator("#inviter-name")).hasText("Joined Page Owner");
        assertThat(page.locator("#invitation-group-name")).hasText("Joinable");
        assertThat(page.locator("#no-thanks")).isVisible();
        assertThat(page.locator("#accept")).isHidden();
        page.locator("#join").click();
        page.waitForURL(url("/groups/" + g));
        assertThat(page.locator("#group-name")).hasText("Joinable");
        assertTrue(memberIds(owner, g).contains(guest.id()));
    }

    // @spec GRP-LINK-012
    @Test
    void noThanksGoesHome() {
        Member owner = member("Declined Link Owner");
        Member guest = member("Declining Link Guest");
        long g = group(owner, "Passed Over");
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + linkToken(owner, g)));
        page.locator("#no-thanks").click();
        page.waitForURL(url("/"));
        assertFalse(memberIds(owner, g).contains(guest.id()));
    }

    // @spec GRP-LINK-013
    @Test
    void memberIsToldTheyAreAlreadyIn() {
        Member owner = member("Already Page Owner");
        long g = group(owner, "Home Ground");
        signInInPage(owner.facebook());
        page.navigate(url("/join/" + linkToken(owner, g)));
        assertThat(page.locator("#invitation-member")).containsText("You're already in Home Ground.");
        assertEquals("/groups/" + g, page.locator("#invitation-member a").getAttribute("href"));
        assertThat(page.locator("#join")).isHidden();
    }

    // @spec GRP-LINK-014
    @Test
    void fullGroupIsExplained() {
        Member owner = member("Full Page Owner");
        Member guest = member("Full Page Guest");
        long g = group(owner, "Sold Out");
        String t = linkToken(owner, g);
        for (int i = 0; i < 49; i++) {
            Long userId = jdbc.queryForObject("INSERT INTO users (facebook_id, display_name, created_at, last_signed_in_at) "
                    + "VALUES (?, ?, now(), now()) RETURNING id", Long.class, "page-filler-" + java.util.UUID.randomUUID(), "Filler " + i);
            jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now(), false)", g, userId);
        }
        signInInPage(guest.facebook());
        page.navigate(url("/join/" + t));
        page.locator("#join").click();
        assertThat(page.locator("#message")).hasText("Sold Out is full.");
    }

    // @spec GRP-LINK-015
    @Test
    void tooManyGroupsIsExplained() {
        Member owner = member("Busy Page Owner");
        Member busy = member("Busy Page Guest");
        long g = group(owner, "One More");
        for (int i = 0; i < 20; i++) {
            group(busy, "Busy Page " + i);
        }
        signInInPage(busy.facebook());
        page.navigate(url("/join/" + linkToken(owner, g)));
        page.locator("#join").click();
        assertThat(page.locator("#message")).hasText("You're in 20 groups already. Leave one to join One More.");
    }
}
