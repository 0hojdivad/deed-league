package deedleague.groups;

import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Locator;
import deedleague.support.Browser;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The groups view and a group's view, in the browser. */
class GroupsPageTest extends UiTest {

    private static long group(Member owner, String name) {
        Browser.Response r = owner.http().sendWithCsrf("POST", "/api/groups", "{\"name\":" + quote(name) + "}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private static long invite(Member from, long g, Member to) {
        Browser.Response r = from.http().sendWithCsrf("POST", "/api/groups/" + g + "/invitations", "{\"userId\":" + to.id() + "}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private static void join(Member owner, long g, Member who) {
        if (!friendIds(owner).contains(who.id())) {
            befriend(owner, who);
        }
        long inv = invite(owner, g, who);
        assertEquals(200, who.http().sendWithCsrf("POST", "/api/group-invitations/" + inv + "/accept", null).status());
    }

    private static List<Long> memberIds(Member m, long g) {
        return Json.array(Json.object(m.http().get("/api/groups/" + g).body()).get("members")).stream()
                .map(u -> Json.id(u.get("id"))).toList();
    }

    private static long propose(Member from, Member to) {
        Browser.Response r = from.http().sendWithCsrf("POST", "/api/spouse-proposals", "{\"friendId\":" + to.id() + "}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private static long spouses(Member a, Member b) {
        befriend(a, b);
        long p = propose(a, b);
        Browser.Response r = b.http().sendWithCsrf("POST", "/api/spouse-proposals/" + p + "/accept", null);
        assertEquals(200, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private void openGroups(Member me) {
        signInInPage(me.facebook());
        page.navigate(url("/groups"));
        assertThat(page.locator("#groups")).isVisible();
    }

    private void openGroup(Member me, long g) {
        signInInPage(me.facebook());
        page.navigate(url("/groups/" + g));
        assertThat(page.locator("#group")).isVisible();
    }

    private Locator item(String list, String attr, long id) {
        return page.locator(list + " > li[" + attr + "='" + id + "']");
    }

    private String browserDate(int daysBack) {
        return (String) page.evaluate("n => { const d = new Date(); d.setDate(d.getDate() - n); return d.getFullYear() + '-' "
                + "+ String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); }", daysBack);
    }

    /** Clicks {@code button}, records the confirmation question, and dismisses it. */
    private String askedWhenDismissed(Locator button) {
        AtomicReference<String> asked = new AtomicReference<>();
        page.onceDialog(d -> {
            asked.set(d.message());
            d.dismiss();
        });
        button.click();
        page.waitForCondition(() -> asked.get() != null);
        return asked.get();
    }

    // @spec GRP-UI-001
    @Test
    void groupsViewListsGroupsAndCreatesOne() {
        Member me = member("Groups Viewer");
        long g = group(me, "Allotment");
        openGroups(me);
        Locator mine = item("#group-list", "data-group-id", g);
        assertThat(mine).containsText("Allotment");
        assertEquals("/groups/" + g, mine.locator("a").getAttribute("href"));

        page.locator("#new-group-name").fill("Brand New");
        page.locator("#create-group").click();
        assertThat(page.locator("#group-list > li")).hasCount(2);
        assertThat(page.locator("#group-list")).containsText("Brand New");
    }

    // @spec GRP-UI-001, GRP-UI-002
    @Test
    void answeringInvitations() {
        Member me = member("Invitation Answerer");
        Member host = member("Invitation Sender");
        Member other = member("Second Sender");
        long g = group(host, "Choir");
        long h = group(other, "Darts");
        befriend(host, me);
        befriend(other, me);
        long inv = invite(host, g, me);
        long declined = invite(other, h, me);
        openGroups(me);
        assertThat(item("#group-invitations", "data-invitation-id", inv)).hasText(java.util.regex.Pattern.compile(
                "Invitation Sender invited you to join Choir\\."));
        item("#group-invitations", "data-invitation-id", declined).locator(".decline").click();
        assertThat(item("#group-invitations", "data-invitation-id", declined)).hasCount(0);
        item("#group-invitations", "data-invitation-id", inv).locator(".accept").click();
        assertThat(item("#group-list", "data-group-id", g)).isVisible();
        assertTrue(memberIds(host, g).contains(me.id()));
        assertFalse(memberIds(other, h).contains(me.id()));
    }

    // @spec GRP-UI-001, GRP-UI-002
    @Test
    void spouseProposals() {
        Member me = member("Proposal Viewer");
        Member suitor = member("Page Suitor");
        Member crush = member("Page Crush");
        befriend(me, suitor);
        befriend(me, crush);
        long incoming = propose(suitor, me);
        openGroups(me);
        Locator in = item("#spouse-proposals", "data-proposal-id", incoming);
        assertThat(in).containsText("Page Suitor wants to start a spouse group with you.");
        in.locator(".decline").click();
        assertThat(in).hasCount(0);

        assertThat(page.locator("#propose-spouse")).isVisible();
        page.locator("#spouse-friend").selectOption(String.valueOf(crush.id()));
        page.locator("#propose").click();
        assertThat(page.locator("#spouse-proposals .cancel")).isVisible();
        assertThat(page.locator("#propose-spouse")).isHidden();
        page.locator("#spouse-proposals .cancel").click();
        assertThat(page.locator("#spouse-proposals .cancel")).hasCount(0);
        assertThat(page.locator("#propose-spouse")).isVisible();

        long again = propose(suitor, me);
        page.reload();
        item("#spouse-proposals", "data-proposal-id", again).locator(".accept").click();
        assertThat(page.locator("#group-list > li")).hasCount(1);
        assertThat(page.locator("#group-list")).containsText("Page Suitor");
        assertThat(page.locator("#propose-spouse")).isHidden();
    }

    // @spec GRP-UI-003
    @Test
    void friendsGroupView() {
        Member me = member("Group Page Member");
        Member owner = member("Group Page Owner");
        Member mate = member("Group Page Mate");
        Member candidate = member("Group Page Candidate");
        long g = group(owner, "Pub Quiz");
        join(owner, g, me);
        join(owner, g, mate);
        befriend(me, mate);
        befriend(me, candidate);
        befriend(mate, candidate);
        Browser.Response d = mate.http().sendWithCsrf("POST", "/api/deeds", "{\"friendId\":" + me.id()
                + ",\"iDidIt\":true,\"description\":\"Quiz lift\",\"points\":12,\"happenedOn\":\"" + today() + "\"}");
        me.http().sendWithCsrf("POST", "/api/deeds/" + Json.id(Json.object(d.body()).get("id")) + "/confirm", null);

        openGroup(me, g);
        assertThat(page.locator("#group-name")).hasText("Pub Quiz");
        assertThat(page.locator(".range")).hasText(new String[] {"All time", "Last year", "Last month", "Last week"});
        assertThat(page.locator(".range[data-range=all]")).hasAttribute("aria-pressed", "true");
        Locator top = page.locator("#leaderboard > li").first();
        assertEquals(String.valueOf(mate.id()), top.getAttribute("data-user-id"));
        assertThat(top.locator(".rank")).hasText("1");
        assertThat(top.locator(".name")).hasText("Group Page Mate");
        assertThat(top.locator(".points")).containsText("12");
        assertThat(top.locator(".deeds")).containsText("1");
        assertThat(top.locator("img")).hasCount(1);
        assertThat(page.locator("#members > li")).hasCount(3);
        assertThat(page.locator("#invite-friend option[value='" + candidate.id() + "']")).hasCount(1);
        assertThat(page.locator("#invite-friend option[value='" + mate.id() + "']")).hasCount(0);
        assertThat(item("#group-suggestions", "data-user-id", candidate.id())).isVisible();
        assertThat(page.locator("#leave-group")).isVisible();
        assertThat(page.locator("#rename-group")).isHidden();
        assertThat(page.locator("#reset-group-link")).isHidden();
        assertThat(page.locator("#members .remove")).hasCount(0);

        item("#group-suggestions", "data-user-id", candidate.id()).locator(".invite").click();
        assertThat(item("#group-suggestions", "data-user-id", candidate.id())).hasCount(0);
        assertEquals(1, Json.array(Json.object(candidate.http().get("/api/groups").body()).get("invitations")).size());
    }

    // @spec GRP-UI-003
    @Test
    void invitingAndDismissing() {
        Member me = member("Inviting Page Owner");
        Member mate = member("Inviting Page Mate");
        Member friend = member("Inviting Page Friend");
        Member dismissed = member("Inviting Page Dismissed");
        long g = group(me, "Invite Page");
        join(me, g, mate);
        befriend(me, friend);
        befriend(me, dismissed);
        befriend(mate, dismissed);
        openGroup(me, g);
        item("#group-suggestions", "data-user-id", dismissed.id()).locator(".dismiss").click();
        assertThat(item("#group-suggestions", "data-user-id", dismissed.id())).hasCount(0);
        page.locator("#invite-friend").selectOption(String.valueOf(friend.id()));
        page.locator("#send-invite").click();
        assertThat(page.locator("#message")).not().hasText("");
        assertEquals(1, Json.array(Json.object(friend.http().get("/api/groups").body()).get("invitations")).size());
    }

    // @spec GRP-UI-004
    @Test
    void rangePickerAsksFromTheRightDay() {
        Member me = member("Range Picker");
        long g = group(me, "Ranged");
        openGroup(me, g);
        String base = url("/api/groups/" + g + "/leaderboard");
        page.waitForCondition(() -> requests.contains("GET " + base));
        for (Object[] c : new Object[][] {{"week", 6}, {"month", 29}, {"year", 364}}) {
            page.locator(".range[data-range=" + c[0] + "]").click();
            String wanted = "GET " + base + "?from=" + browserDate((Integer) c[1]);
            page.waitForCondition(() -> requests.contains(wanted));
            assertThat(page.locator(".range[data-range=" + c[0] + "]")).hasAttribute("aria-pressed", "true");
            assertThat(page.locator(".range[data-range=all]")).hasAttribute("aria-pressed", "false");
        }
        assertEquals(LocalDate.parse(browserDate(6)).plusDays(6), LocalDate.parse(browserDate(0)));
    }

    // @spec GRP-UI-005
    @Test
    void ownerControls() {
        Member owner = member("Page Owner Controls");
        Member mate = member("Page Owner Mate");
        long g = group(owner, "Owned");
        join(owner, g, mate);
        openGroup(owner, g);
        assertThat(page.locator("#rename-group")).isVisible();
        assertThat(item("#members", "data-user-id", mate.id()).locator(".remove")).isVisible();
        assertThat(item("#members", "data-user-id", owner.id()).locator(".remove")).hasCount(0);
        String link = (String) Json.object(owner.http().get("/api/groups/" + g + "/invite-link").body()).get("url");
        assertThat(page.locator("#group-link")).hasText(link);
        assertThat(page.locator("#group .copy-link")).isVisible();
        assertThat(page.locator("#reset-group-link")).isVisible();

        page.locator("#rename-group").click();
        page.locator("#rename-input").fill("Renamed Here");
        page.locator("#save-name").click();
        assertThat(page.locator("#group-name")).hasText("Renamed Here");
    }

    // @spec GRP-UI-006
    @Test
    void spouseGroupView() {
        Member me = member("Spouse Page Me");
        Member partner = member("Spouse Page Partner");
        long g = spouses(me, partner);
        Browser.Response d = me.http().sendWithCsrf("POST", "/api/deeds", "{\"friendId\":" + partner.id()
                + ",\"iDidIt\":true,\"description\":\"Tea\",\"points\":12,\"happenedOn\":\"" + today() + "\"}");
        partner.http().sendWithCsrf("POST", "/api/deeds/" + Json.id(Json.object(d.body()).get("id")) + "/confirm", null);
        openGroup(me, g);
        assertThat(page.locator("#spouse-view")).isVisible();
        assertThat(page.locator("#partners")).containsText("Spouse Page Me");
        assertThat(page.locator("#partners")).containsText("Spouse Page Partner");
        assertThat(page.locator("#spouse-balance")).hasText("You're 12 ahead");
        assertThat(page.locator("#spouse-view .points-guide")).containsText("Letting them go on a weekend away with friends");
        assertThat(page.locator("#leave-group")).isVisible();
        assertThat(page.locator("#leaderboard")).isHidden();
        assertThat(page.locator(".range")).hasCount(0);
    }

    // @spec GRP-UI-007
    @Test
    void confirmations() {
        Member owner = member("Confirming Owner");
        Member mate = member("Confirming Mate");
        long g = group(owner, "Careful Club");
        join(owner, g, mate);
        openGroup(owner, g);
        assertEquals("Remove Confirming Mate from Careful Club?",
                askedWhenDismissed(item("#members", "data-user-id", mate.id()).locator(".remove")));
        assertTrue(memberIds(owner, g).contains(mate.id()), "removed without confirmation");
        String link = (String) Json.object(owner.http().get("/api/groups/" + g + "/invite-link").body()).get("url");
        assertEquals("Make a new link? The current link will stop working.", askedWhenDismissed(page.locator("#reset-group-link")));
        assertEquals(link, Json.object(owner.http().get("/api/groups/" + g + "/invite-link").body()).get("url"));
        assertEquals("Leave Careful Club?", askedWhenDismissed(page.locator("#leave-group")));
        assertTrue(memberIds(owner, g).contains(owner.id()), "left without confirmation");

        page.onceDialog(Dialog::accept);
        item("#members", "data-user-id", mate.id()).locator(".remove").click();
        assertThat(item("#members", "data-user-id", mate.id())).hasCount(0);
        page.onceDialog(Dialog::accept);
        page.locator("#leave-group").click();
        page.waitForURL(url("/groups"));
    }

    // @spec GRP-UI-007
    @Test
    void leavingASpouseGroupAsksFirst() {
        Member me = member("Spouse Leaver");
        Member partner = member("Spouse Left Behind");
        long g = spouses(me, partner);
        openGroup(me, g);
        assertEquals("Leave your spouse group with Spouse Left Behind? It ends for both of you.",
                askedWhenDismissed(page.locator("#leave-group")));
        assertEquals(partner.id(), Json.id(Json.object(Json.object(me.http().get("/api/spouse").body()).get("partner")).get("id")));
    }

    // @spec GRP-UI-008
    @Test
    void namesAreText() {
        Member owner = member("<img src=x onerror=alert(1)> Owner");
        long g = group(owner, "<img src=y onerror=alert(2)> Group");
        openGroups(owner);
        assertThat(page.locator("#group-list")).containsText("<img src=y onerror=alert(2)> Group");
        page.navigate(url("/groups/" + g));
        assertThat(page.locator("#group-name")).hasText("<img src=y onerror=alert(2)> Group");
        assertThat(page.locator("#leaderboard")).containsText("<img src=x onerror=alert(1)> Owner");
        assertThat(page.locator("img[src=x], img[src=y]")).hasCount(0);
    }

    // @spec GRP-UI-009
    @Test
    void signedOutVisitorSeesSignIn() {
        for (String path : List.of("/groups", "/groups/1")) {
            page.navigate(url(path));
            assertOnlyState("#signed-out");
            assertThat(page.locator("#groups")).isHidden();
            assertThat(page.locator("#group")).isHidden();
        }
    }

    // @spec GRP-UI-010
    @Test
    void unknownGroup() {
        Member me = member("Lost Visitor");
        Member other = member("Someone Else's Owner");
        long theirs = group(other, "Not Yours");
        signInInPage(me.facebook());
        for (String path : List.of("/groups/" + theirs, "/groups/999999999", "/groups/abc")) {
            page.navigate(url(path));
            assertThat(page.locator("#group-not-found")).isVisible();
            assertEquals("/groups", page.locator("#group-not-found a").getAttribute("href"));
            assertThat(page.locator("#group-not-found")).not().containsText("Not Yours");
        }
    }

    // @spec GRP-UI-011
    @Test
    void refusedInvitationIsExplained() {
        Member owner = member("Refused Page Owner");
        Member refuser = member("Page Refuser");
        long g = group(owner, "Refused Page");
        befriend(owner, refuser);
        long inv = invite(owner, g, refuser);
        refuser.http().sendWithCsrf("POST", "/api/group-invitations/" + inv + "/decline", null);
        openGroup(owner, g);
        page.locator("#invite-friend").selectOption(String.valueOf(refuser.id()));
        page.locator("#send-invite").click();
        assertThat(page.locator("#message")).hasText("Page Refuser can't be invited to this group.");
    }
}
