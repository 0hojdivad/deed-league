package deedleague.achievements;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Route;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The achievements section of the dashboard, in the browser. */
class AchievementsPageTest extends UiTest {

    private void deed(Member doer, Member recipient, int points) {
        jdbc.update("""
                INSERT INTO deeds (creator_id, other_id, creator_did_it, description, points, happened_on, status, created_at,
                                   changed_at, decided_at)
                VALUES (?, ?, true, 'Helped', ?, ?, 'confirmed', now(), now(), now())
                """, doer.id(), recipient.id(), points, LocalDate.now(ZoneOffset.UTC));
    }

    private Locator tile(String key) {
        return page.locator("#achievements > li[data-key='" + key + "']");
    }

    private void openDashboard(Member me) {
        signInInPage(me.facebook());
        assertThat(page.locator("#achievements > li")).hasCount(14);
    }

    private String browserDate() {
        return (String) page.evaluate("() => { const d = new Date(); return d.getFullYear() + '-' "
                + "+ String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); }");
    }

    private long achievementRequests() {
        return requests.stream().filter(r -> r.equals("GET " + url("/api/achievements"))).count();
    }

    // @spec ACH-UI-001
    @Test
    void headingAndTilesInOrder() {
        Member me = member("Tiles Me");
        Member pal = member("Tiles Pal");
        deed(me, pal, 100);
        openDashboard(me);
        assertThat(page.locator("#achievements-heading")).hasText("Achievements · 3 of 14");
        List<String> shown = new ArrayList<>();
        for (Locator li : page.locator("#achievements > li").all()) {
            shown.add(li.getAttribute("data-key"));
        }
        List<String> api = Json.array(me.http().get("/api/achievements").body()).stream().map(a -> (String) a.get("key")).toList();
        assertEquals(api, shown);
    }

    // @spec ACH-UI-002
    @Test
    void earnedTiles() {
        Member me = member("Earned Me");
        Member pal = member("Earned Pal");
        deed(me, pal, 100);
        openDashboard(me);
        Locator big = tile("big-hearted");
        assertThat(big.locator(".emoji")).hasText("❤️");
        assertThat(big.locator(".name")).hasText("Big-hearted");
        assertThat(big.locator(".description")).hasText("Do a single good deed worth 100 points");
        assertThat(big.locator(".earned")).hasText("Earned " + browserDate());
        assertThat(big.locator(".new")).hasText("New!");
        assertThat(big).not().hasClass(java.util.regex.Pattern.compile("\\blocked\\b"));
        page.reload();
        assertThat(page.locator("#achievements > li")).hasCount(14);
        assertThat(tile("big-hearted").locator(".new")).hasCount(0);
    }

    // @spec ACH-UI-003
    @Test
    void lockedTilesAreGreyedWithProgress() {
        Member me = member("Locked Me");
        Member pal = member("Locked Pal");
        for (int i = 0; i < 4; i++) {
            deed(me, pal, 80);
        }
        openDashboard(me);
        Locator egg = tile("good-egg");
        assertThat(egg).hasClass(java.util.regex.Pattern.compile("\\blocked\\b"));
        double opacity = Double.parseDouble((String) egg.evaluate("e => getComputedStyle(e).opacity"));
        String filter = (String) egg.evaluate("e => getComputedStyle(e).filter");
        assertTrue(opacity < 1 || filter.contains("grayscale"), "a locked tile is not greyed");
        assertThat(egg.locator(".name")).hasText("Good egg");
        assertThat(egg.locator(".description")).hasText("Give 500 points");
        assertThat(egg.locator(".progress")).hasText("320 of 500 points");
        assertThat(tile("regular").locator(".progress")).hasText("4 of 10 deeds");
        assertThat(tile("on-a-roll").locator(".progress")).hasText("1 of 4 weeks");
        assertThat(tile("spreading-kindness").locator(".progress")).hasText("1 of 5 people");
        assertThat(tile("sweethearts").locator(".progress")).hasText("0 of 10 deeds");
        assertThat(tile("big-hearted").locator(".progress")).hasCount(0);
        assertThat(tile("first-thanks").locator(".progress")).hasCount(0);
        assertThat(tile("good-egg").locator(".earned")).hasCount(0);
    }

    // @spec ACH-UI-004
    @Test
    void newOnesAreMarkedSeenOnceByKey() {
        Member me = member("Seeing Me");
        Member pal = member("Seeing Pal");
        deed(me, pal, 100);
        List<String> bodies = new CopyOnWriteArrayList<>();
        page.onRequest(r -> {
            if (r.method().equals("POST") && r.url().endsWith("/api/achievements/seen")) {
                bodies.add(r.postData());
            }
        });
        openDashboard(me);
        page.waitForCondition(() -> bodies.size() == 1);
        page.waitForTimeout(500);
        assertEquals(1, bodies.size(), "seen posted more than once");
        List<Object> keys = Json.object(bodies.get(0)).get("keys") instanceof List<?> l ? new ArrayList<>(l) : List.of();
        assertEquals(java.util.Set.of("first-good-deed", "helping-hand", "big-hearted"), new java.util.HashSet<>(keys));
        assertEquals(false, Json.array(me.http().get("/api/achievements").body()).stream()
                .filter(a -> "big-hearted".equals(a.get("key"))).findFirst().orElseThrow().get("new"));
    }

    // @spec ACH-UI-004
    @Test
    void nothingNewPostsNothing() {
        Member me = member("Nothing New");
        List<String> posts = new CopyOnWriteArrayList<>();
        page.onRequest(r -> {
            if (r.method().equals("POST") && r.url().endsWith("/api/achievements/seen")) {
                posts.add(r.url());
            }
        });
        openDashboard(me);
        page.waitForTimeout(800);
        assertEquals(List.of(), posts);
    }

    // @spec ACH-UI-005
    @Test
    void rangeChangesLeaveAchievementsAlone() {
        Member me = member("Range Ignorer");
        openDashboard(me);
        assertEquals(1, achievementRequests());
        page.locator(".dash-range[data-range=week]").click();
        page.waitForCondition(() -> requests.stream().anyMatch(r -> r.startsWith("GET " + url("/api/dashboard?from="))));
        page.waitForTimeout(500);
        assertEquals(1, achievementRequests(), "the range asked for achievements again");
        assertThat(page.locator("#achievements > li")).hasCount(14);
    }

    // @spec ACH-UI-006
    @Test
    void failureIsShownInTheSectionOnly() {
        Member me = member("Failing Badges");
        page.route("**/api/achievements", r -> r.fulfill(new Route.FulfillOptions().setStatus(500)
                .setContentType("application/json").setBody("{\"error\":\"internal_error\"}")));
        signInInPage(me.facebook());
        assertThat(page.locator("#achievements-error")).hasText("Achievements couldn't be loaded.");
        assertThat(page.locator("#points-donut .donut-label")).hasText("No deeds yet");
        assertThat(page.locator("#message")).hasText("");
        page.waitForTimeout(1500);
        assertEquals(1, achievementRequests(), "achievements were asked for again");
        page.locator("h1 a").click();
        page.waitForCondition(() -> achievementRequests() == 2);
    }

    // @spec ACH-UI-007
    @Test
    void emojiAreHiddenFromScreenReaders() {
        openDashboard(member("Quiet Emoji"));
        for (Locator emoji : page.locator("#achievements .emoji").all()) {
            assertEquals("true", emoji.getAttribute("aria-hidden"));
        }
        assertThat(page.locator("#achievements .emoji")).hasCount(14);
    }
}
