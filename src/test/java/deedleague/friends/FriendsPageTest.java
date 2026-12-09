package deedleague.friends;

import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Locator;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The friends page at /friends, in the browser. */
class FriendsPageTest extends UiTest {

    private Locator item(String list, long id) {
        return page.locator(list + " > li[data-user-id='" + id + "']");
    }

    private Locator request(String list, long id) {
        return page.locator(list + " > li[data-request-id='" + id + "']");
    }

    private void openFriends(Member me) {
        signInInPage(me.facebook());
        page.navigate(url("/friends"));
        assertThat(page.locator("#friends")).isVisible();
    }

    // @spec FRND-UI-001
    @Test
    void showsEverySection() {
        Member me = member("Page Owner");
        Member friend = member("Page Friend");
        Member hub = member("Page Hub");
        Member asker = member("Page Asker");
        Member asked = member("Page Asked");
        Member suggested = member("Page Suggested");
        befriend(me, friend);
        befriend(me, hub);
        for (Member m : new Member[] {asker, asked, suggested}) {
            befriend(hub, m);
        }
        long in = Json.id(Json.object(asker.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + me.id() + "}").body()).get("id"));
        long out = Json.id(Json.object(me.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + asked.id() + "}").body()).get("id"));

        openFriends(me);
        assertThat(item("#friend-list", friend.id())).containsText("Page Friend");
        assertThat(item("#friend-list", friend.id()).locator(".remove")).isVisible();
        assertThat(request("#incoming", in)).containsText("Page Asker");
        assertThat(request("#incoming", in).locator(".accept")).isVisible();
        assertThat(request("#incoming", in).locator(".decline")).isVisible();
        assertThat(request("#outgoing", out)).containsText("Page Asked");
        assertThat(request("#outgoing", out).locator(".cancel")).isVisible();
        assertThat(item("#suggestions", suggested.id())).containsText("Page Suggested");
        assertThat(item("#suggestions", suggested.id()).locator(".add")).isVisible();
        assertThat(item("#suggestions", suggested.id()).locator(".dismiss")).isVisible();
        assertThat(page.locator("#invite-link")).hasText(inviteLink(me));
        assertThat(page.locator("#friends .copy-link")).isVisible();
        assertThat(page.locator("#reset-link")).isVisible();
        assertEquals("/friends/facebook", page.locator("#find-facebook").getAttribute("href"));
    }

    // @spec FRND-UI-001
    @Test
    void buttonsDoTheirThing() {
        Member me = member("Button Owner");
        Member hub = member("Button Hub");
        Member asker = member("Button Asker");
        Member decl = member("Button Declined");
        Member cand = member("Button Candidate");
        Member dism = member("Button Dismissed");
        befriend(me, hub);
        for (Member m : new Member[] {asker, decl, cand, dism}) {
            befriend(hub, m);
        }
        long in = Json.id(Json.object(asker.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + me.id() + "}").body()).get("id"));
        long in2 = Json.id(Json.object(decl.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + me.id() + "}").body()).get("id"));
        openFriends(me);

        request("#incoming", in).locator(".accept").click();
        assertThat(item("#friend-list", asker.id())).isVisible();
        request("#incoming", in2).locator(".decline").click();
        assertThat(request("#incoming", in2)).hasCount(0);

        item("#suggestions", cand.id()).locator(".add").click();
        assertThat(page.locator("#outgoing > li")).hasCount(1);
        assertThat(page.locator("#outgoing > li")).containsText("Button Candidate");
        page.locator("#outgoing > li .cancel").click();
        assertThat(page.locator("#outgoing > li")).hasCount(0);

        item("#suggestions", dism.id()).locator(".dismiss").click();
        assertThat(item("#suggestions", dism.id())).hasCount(0);
        assertFalse(suggestionIds(me).contains(dism.id()));
    }

    // @spec FRND-UI-002
    @Test
    void facebookOutcomeIsShownThenRemovedFromTheAddress() {
        Member me = member("Outcome Owner");
        signInInPage(me.facebook());
        page.navigate(url("/friends?facebook=found"));
        assertThat(page.locator("#message")).hasText("Your Facebook friends on DeedLeague are now in your suggestions.");
        page.waitForURL(url("/friends"));
        page.navigate(url("/friends?facebook=failed"));
        assertThat(page.locator("#message")).hasText("Your Facebook friends couldn't be found. Please try again.");
        page.waitForURL(url("/friends"));
    }

    // @spec FRND-UI-003
    @Test
    void removingAsksFirst() {
        Member me = member("Careful Remover");
        Member friend = member("Nearly Removed");
        befriend(me, friend);
        openFriends(me);
        AtomicReference<String> asked = new AtomicReference<>();
        page.onceDialog(d -> {
            asked.set(d.message());
            d.dismiss();
        });
        item("#friend-list", friend.id()).locator(".remove").click();
        page.waitForCondition(() -> asked.get() != null);
        assertEquals("Remove Nearly Removed from your friends?", asked.get());
        assertTrue(friendIds(me).contains(friend.id()), "removed without confirmation");

        page.onceDialog(Dialog::accept);
        item("#friend-list", friend.id()).locator(".remove").click();
        assertThat(item("#friend-list", friend.id())).hasCount(0);
        assertFalse(friendIds(me).contains(friend.id()));
    }

    // @spec FRND-UI-004
    @Test
    void resetAsksFirstAndShowsTheNewLink() {
        Member me = member("Careful Resetter");
        String old = inviteLink(me);
        openFriends(me);
        AtomicReference<String> asked = new AtomicReference<>();
        page.onceDialog(d -> {
            asked.set(d.message());
            d.dismiss();
        });
        page.locator("#reset-link").click();
        page.waitForCondition(() -> asked.get() != null);
        assertEquals("Make a new link? Your current link will stop working.", asked.get());
        assertEquals(old, inviteLink(me), "reset without confirmation");

        page.onceDialog(Dialog::accept);
        page.locator("#reset-link").click();
        assertThat(page.locator("#invite-link")).not().hasText(old);
        assertNotEquals(old, inviteLink(me));
        assertThat(page.locator("#invite-link")).hasText(inviteLink(me));
    }

    // @spec FRND-UI-005
    @Test
    void namesAreText() {
        Member me = member("Text Owner");
        Member odd = member("<img src=x onerror=alert(1)> Odd");
        befriend(me, odd);
        openFriends(me);
        assertThat(item("#friend-list", odd.id())).containsText("<img src=x onerror=alert(1)> Odd");
        assertThat(page.locator("#friend-list img[src=x]")).hasCount(0);
    }

    // @spec FRND-UI-006
    @Test
    void signedOutVisitorSeesSignIn() {
        page.navigate(url("/friends"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#friends")).isHidden();
    }
}
