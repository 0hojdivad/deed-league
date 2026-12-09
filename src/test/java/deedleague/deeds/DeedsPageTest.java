package deedleague.deeds;

import com.microsoft.playwright.Locator;
import deedleague.support.Browser;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The deeds view at /deeds, and balances in the friends view, in the browser. */
class DeedsPageTest extends UiTest {

    static final List<String> FRIENDS_GUIDE = List.of("Buying a coffee", "Lending a phone charger for the day",
            "Picking up shopping", "Cooking dinner", "A lift to the airport", "Helping move house",
            "Looking after the pets for a week", "Being there for someone through a really tough time");

    private Locator deed(String list, long id) {
        return page.locator(list + " > li[data-deed-id='" + id + "']");
    }

    private Member[] pair(String a, String b) {
        Member x = member(a);
        Member y = member(b);
        befriend(x, y);
        return new Member[] {x, y};
    }

    private static long recordByApi(Member creator, Member friend, boolean iDidIt, int points, String description) {
        Browser.Response r = creator.http().sendWithCsrf("POST", "/api/deeds", "{\"friendId\":" + friend.id() + ",\"iDidIt\":" + iDidIt
                + ",\"description\":" + quote(description) + ",\"points\":" + points + ",\"happenedOn\":\"" + today() + "\"}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private void openDeeds(Member me) {
        signInInPage(me.facebook());
        page.navigate(url("/deeds"));
        assertThat(page.locator("#deeds")).isVisible();
    }

    private void assertGuide(Locator guide) {
        assertThat(guide).isVisible();
        for (String example : FRIENDS_GUIDE) {
            assertThat(guide).containsText(example);
        }
        assertThat(guide).containsText("100");
        assertThat(guide).not().containsText("Making a cup of tea");
    }

    // @spec DEED-UI-001, DEED-GUIDE-001
    @Test
    void recordingAFriendDeed() {
        Member[] p = pair("Form Filler", "Form Friend");
        openDeeds(p[0]);
        String browserToday = (String) page.evaluate("() => { const d = new Date(); return d.getFullYear() + '-' "
                + "+ String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); }");
        assertEquals(browserToday, page.locator("#new-day").inputValue(), "the day does not default to today");
        assertGuide(page.locator("#record-deed .points-guide"));
        assertThat(page.locator("#deed-with option[value='" + p[1].id() + "']")).hasText("Form Friend");
        assertThat(page.locator("#deed-with option[value='invitee']")).hasText("Someone not on DeedLeague yet");

        page.locator("#deed-with").selectOption(String.valueOf(p[1].id()));
        page.locator("input[name=who][value=them]").check();
        page.locator("#new-description").fill("Cooked a feast");
        page.locator("#new-points").fill("20");
        page.locator("#record").click();
        assertThat(page.locator("#waiting-on-them > li")).hasCount(1);
        assertThat(page.locator("#waiting-on-them > li")).containsText("Cooked a feast");

        Map<String, Object> theirs = Json.array(Json.object(p[1].http().get("/api/deeds").body()).get("waitingOnMe")).get(0);
        assertEquals(true, theirs.get("iDidIt"));
        assertEquals(20, ((Number) theirs.get("points")).intValue());
        assertEquals(LocalDate.now(ZoneId.systemDefault()).toString(), theirs.get("happenedOn"));
    }

    // @spec DEED-UI-001, DEED-UI-002
    @Test
    void recordingAnInviteeDeedShowsTheLink() {
        Member me = member("Invite Form");
        openDeeds(me);
        assertThat(page.locator("#invitee-name")).isHidden();
        page.locator("#deed-with").selectOption("invitee");
        assertThat(page.locator("#invitee-name")).isVisible();
        page.locator("#invitee-name").fill("Cousin Jo");
        page.locator("input[name=who][value=me]").check();
        page.locator("#new-description").fill("Fixed the bike");
        page.locator("#new-points").fill("10");
        page.locator("#record").click();
        assertThat(page.locator("#new-invite")).isVisible();
        assertThat(page.locator("#new-invite-link")).containsText("/join/");
        assertThat(page.locator("#new-invite .copy-link")).isVisible();
        assertThat(page.locator("#waiting-on-them > li")).containsText("Cousin Jo");
    }

    // @spec DEED-UI-003, DEED-GUIDE-001
    @Test
    void waitingOnMeHasItsButtons() {
        Member[] p = pair("Button Asker", "Button Answerer");
        long a = recordByApi(p[0], p[1], true, 10, "Confirm me");
        long b = recordByApi(p[0], p[1], true, 10, "Decline me");
        long c = recordByApi(p[0], p[1], true, 10, "Haggle me");
        long r = recordByApi(p[0], p[1], true, 10, "Remove me");
        p[1].http().sendWithCsrf("POST", "/api/deeds/" + r + "/confirm", null);
        p[0].http().sendWithCsrf("POST", "/api/deeds/" + r + "/removal", null);
        openDeeds(p[1]);

        deed("#waiting-on-me", a).locator(".confirm").click();
        assertThat(deed("#deed-history", a)).containsText("Confirm me");
        deed("#waiting-on-me", b).locator(".decline").click();
        assertThat(deed("#deed-history", b)).isVisible();

        deed("#waiting-on-me", c).locator(".change-points").click();
        assertGuide(deed("#waiting-on-me", c).locator(".points-guide"));
        deed("#waiting-on-me", c).locator(".points-input").fill("7");
        deed("#waiting-on-me", c).locator(".save-points").click();
        assertThat(deed("#waiting-on-them", c)).containsText("7");

        assertThat(deed("#waiting-on-me", r).locator(".agree")).isVisible();
        deed("#waiting-on-me", r).locator(".refuse").click();
        assertThat(deed("#deed-history", r)).isVisible();
    }

    // @spec DEED-UI-003
    @Test
    void noChangePointsAfterThreeChanges() {
        Member[] p = pair("Limit Page One", "Limit Page Two");
        long d = recordByApi(p[0], p[1], true, 10, "Haggled out");
        p[1].http().sendWithCsrf("POST", "/api/deeds/" + d + "/points", "{\"points\":9}");
        p[0].http().sendWithCsrf("POST", "/api/deeds/" + d + "/points", "{\"points\":8}");
        p[1].http().sendWithCsrf("POST", "/api/deeds/" + d + "/points", "{\"points\":7}");
        openDeeds(p[0]);
        assertThat(deed("#waiting-on-me", d).locator(".confirm")).isVisible();
        assertThat(deed("#waiting-on-me", d).locator(".change-points")).hasCount(0);
    }

    // @spec DEED-UI-004
    @Test
    void waitingOnThemOffersWithdrawAndTheLink() {
        Member[] p = pair("Withdraw Page", "Withdraw Friend");
        long d = recordByApi(p[0], p[1], true, 10, "Withdraw me");
        long invited = deedInvitation(p[0], true, 5, "Invitee waiting").deedId();
        openDeeds(p[0]);
        assertThat(deed("#waiting-on-them", invited).locator(".invite-link")).containsText("/join/");
        assertThat(deed("#waiting-on-them", invited).locator(".copy-link")).isVisible();
        deed("#waiting-on-them", d).locator(".withdraw").click();
        assertThat(deed("#deed-history", d)).isVisible();
    }

    // @spec DEED-UI-005
    @Test
    void historyOffersRemoval() {
        Member[] p = pair("History Page", "History Friend");
        long d = recordByApi(p[0], p[1], true, 10, "Remove later");
        p[1].http().sendWithCsrf("POST", "/api/deeds/" + d + "/confirm", null);
        openDeeds(p[0]);
        deed("#deed-history", d).locator(".ask-remove").click();
        assertThat(deed("#waiting-on-them", d).locator(".cancel-removal")).isVisible();
        deed("#waiting-on-them", d).locator(".cancel-removal").click();
        assertThat(deed("#deed-history", d).locator(".ask-remove")).isVisible();
    }

    // @spec DEED-UI-006
    @Test
    void deedsShowTheirDetailsAsText() {
        Member[] p = pair("Detail Page", "<b>Bold</b> Friend");
        long d = recordByApi(p[0], p[1], false, 33, "<img src=x onerror=alert(1)> trick");
        openDeeds(p[0]);
        Locator item = deed("#waiting-on-them", d);
        assertThat(item).containsText("<b>Bold</b> Friend");
        assertThat(item).containsText("<img src=x onerror=alert(1)> trick");
        assertThat(item).containsText("33");
        assertThat(item).containsText("pending");
        assertTrue(item.textContent().contains(today().substring(0, 4)), "no day shown");
        assertThat(page.locator("#deeds img[src=x]")).hasCount(0);
        assertThat(page.locator("#deeds b")).hasCount(0);
    }

    // @spec DEED-UI-007
    @Test
    void changedDeedIsReported() {
        Member[] p = pair("Stale Page", "Stale Friend");
        long d = recordByApi(p[0], p[1], true, 10, "Changed under you");
        openDeeds(p[1]);
        assertThat(deed("#waiting-on-me", d)).isVisible();
        p[0].http().sendWithCsrf("POST", "/api/deeds/" + d + "/withdraw", null);
        deed("#waiting-on-me", d).locator(".confirm").click();
        assertThat(page.locator("#message")).hasText("That deed has changed. Here it is as it is now.");
        assertThat(deed("#deed-history", d)).containsText("withdrawn");
    }

    // @spec DEED-UI-008
    @Test
    void signedOutVisitorSeesSignIn() {
        page.navigate(url("/deeds"));
        assertOnlyState("#signed-out");
        assertThat(page.locator("#deeds")).isHidden();
    }

    // @spec DEED-BAL-002
    @Test
    void balancesBesideFriends() {
        Member me = member("Balance Viewer");
        Member ahead = member("Sam Behind");
        Member behind = member("Kim Ahead");
        Member square = member("Lee Square");
        for (Member f : List.of(ahead, behind, square)) {
            befriend(me, f);
        }
        long mine = recordByApi(me, ahead, true, 12, "I did more");
        ahead.http().sendWithCsrf("POST", "/api/deeds/" + mine + "/confirm", null);
        long theirs = recordByApi(behind, me, true, 30, "They did more");
        me.http().sendWithCsrf("POST", "/api/deeds/" + theirs + "/confirm", null);
        signInInPage(me.facebook());
        page.navigate(url("/friends"));
        assertThat(page.locator("#friend-list > li[data-user-id='" + ahead.id() + "'] .balance")).hasText("You're 12 ahead");
        assertThat(page.locator("#friend-list > li[data-user-id='" + behind.id() + "'] .balance")).hasText("Kim Ahead is 30 ahead");
        assertThat(page.locator("#friend-list > li[data-user-id='" + square.id() + "'] .balance")).hasText("All square");
    }

    static final List<String> SPOUSE_GUIDE = List.of("Making a cup of tea", "Taking the bins out without being asked",
            "Doing the washing-up when it was their turn", "Cooking a special dinner", "Breakfast in bed",
            "Assembling the flat-pack wardrobe", "Planning a surprise date night", "Letting them go on a weekend away with friends");

    private void assertSpouseGuide(Locator guide) {
        assertThat(guide).isVisible();
        for (String example : SPOUSE_GUIDE) {
            assertThat(guide).containsText(example);
        }
        assertThat(guide).not().containsText("Buying a coffee");
    }

    /** Makes the two a spouse group (they must already be friends). */
    private static void pairUp(Member a, Member b) {
        Browser.Response p = a.http().sendWithCsrf("POST", "/api/spouse-proposals", "{\"friendId\":" + b.id() + "}");
        assertEquals(201, p.status(), p.body());
        Browser.Response ok = b.http().sendWithCsrf("POST", "/api/spouse-proposals/" + Json.id(Json.object(p.body()).get("id")) + "/accept", null);
        assertEquals(200, ok.status(), ok.body());
    }

    // @spec DEED-GUIDE-002, DEED-GUIDE-003, DEED-GUIDE-001
    @Test
    void spouseGuideForThePartner() {
        Member[] p = pair("Guide Spouse Me", "Guide Spouse Partner");
        Member friend = member("Guide Plain Friend");
        befriend(p[0], friend);
        pairUp(p[0], p[1]);
        openDeeds(p[0]);
        page.locator("#deed-with").selectOption(String.valueOf(p[1].id()));
        assertSpouseGuide(page.locator("#record-deed .points-guide"));
        page.locator("#deed-with").selectOption(String.valueOf(friend.id()));
        assertGuide(page.locator("#record-deed .points-guide"));
        page.locator("#deed-with").selectOption("invitee");
        assertGuide(page.locator("#record-deed .points-guide"));
        page.locator("#deed-with").selectOption(String.valueOf(p[1].id()));
        assertSpouseGuide(page.locator("#record-deed .points-guide"));
    }

    // @spec DEED-GUIDE-002, DEED-GUIDE-001
    @Test
    void spouseGuideWhenChangingAPartnersPoints() {
        Member[] p = pair("Haggling Spouse", "Haggled Spouse");
        Member friend = member("Haggling Friend");
        befriend(p[1], friend);
        pairUp(p[0], p[1]);
        long fromPartner = recordByApi(p[0], p[1], true, 10, "Made tea");
        long fromFriend = recordByApi(friend, p[1], true, 10, "Lent a charger");
        openDeeds(p[1]);
        deed("#waiting-on-me", fromPartner).locator(".change-points").click();
        assertSpouseGuide(deed("#waiting-on-me", fromPartner).locator(".points-guide"));
        deed("#waiting-on-me", fromFriend).locator(".change-points").click();
        assertGuide(deed("#waiting-on-me", fromFriend).locator(".points-guide"));
    }
}
