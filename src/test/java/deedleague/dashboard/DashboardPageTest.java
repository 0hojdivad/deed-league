package deedleague.dashboard;

import com.microsoft.playwright.Browser.NewContextOptions;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.ReducedMotion;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import deedleague.support.Json;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dashboard on the signed-in home view, in the browser. */
class DashboardPageTest extends UiTest {

    // ---------------------------------------------------------------------------------------------
    // Set-up through the API

    private static long group(Member owner, String name) {
        Browser.Response r = owner.http().sendWithCsrf("POST", "/api/groups", "{\"name\":" + quote(name) + "}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    private static void join(Member owner, long g, Member who) {
        if (!friendIds(owner).contains(who.id())) {
            befriend(owner, who);
        }
        Browser.Response inv = owner.http().sendWithCsrf("POST", "/api/groups/" + g + "/invitations", "{\"userId\":" + who.id() + "}");
        assertEquals(201, inv.status(), inv.body());
        assertEquals(200, who.http().sendWithCsrf("POST", "/api/group-invitations/" + Json.id(Json.object(inv.body()).get("id")) + "/accept",
                null).status());
    }

    private static void spouses(Member a, Member b) {
        if (!friendIds(a).contains(b.id())) {
            befriend(a, b);
        }
        Browser.Response p = a.http().sendWithCsrf("POST", "/api/spouse-proposals", "{\"friendId\":" + b.id() + "}");
        assertEquals(201, p.status(), p.body());
        assertEquals(200, b.http().sendWithCsrf("POST", "/api/spouse-proposals/" + Json.id(Json.object(p.body()).get("id")) + "/accept",
                null).status());
    }

    private static void confirmed(Member doer, Member recipient, int points, LocalDate day) {
        Browser.Response r = doer.http().sendWithCsrf("POST", "/api/deeds", "{\"friendId\":" + recipient.id()
                + ",\"iDidIt\":true,\"description\":\"Helped\",\"points\":" + points + ",\"happenedOn\":\"" + day + "\"}");
        assertEquals(201, r.status(), r.body());
        assertEquals(200, recipient.http().sendWithCsrf("POST", "/api/deeds/" + Json.id(Json.object(r.body()).get("id")) + "/confirm", null).status());
    }

    private static void confirmed(Member doer, Member recipient, int points) {
        confirmed(doer, recipient, points, LocalDate.now(ZoneOffset.UTC));
    }

    private static LocalDate daysAgo(int n) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(n);
    }

    /** A signed-up person whose picture lives on the routed test picture host. */
    private Member memberWithPicture(String name) {
        Browser b = browser();
        FakeFacebook.Person p = personWithPicture(name);
        signedIn(b, p);
        return new Member(Json.id(Json.object(b.get("/api/me").body()).get("id")), name, p, b);
    }

    // ---------------------------------------------------------------------------------------------
    // The page

    private void openDashboard(Member me) {
        signInInPage(me.facebook());
        assertThat(page.locator("#dashboard")).isVisible();
        assertThat(page.locator("#points-donut .donut-label")).not().hasText("");
    }

    private String browserDate(int daysBack) {
        return (String) page.evaluate("n => { const d = new Date(); d.setDate(d.getDate() - n); return d.getFullYear() + '-' "
                + "+ String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); }", daysBack);
    }

    /** The colour a CSS custom property resolves to, as getComputedStyle writes colours. */
    private String brandColour(String property) {
        return (String) page.evaluate("p => { const probe = document.createElement('div'); probe.style.color = `var(${p})`; "
                + "document.body.append(probe); const c = getComputedStyle(probe).color; probe.remove(); return c; }", property);
    }

    /** The share of the ring an arc covers: the first number of its stroke-dasharray, out of a pathLength of 100. */
    private static double share(Locator arc) {
        assertEquals("100", arc.getAttribute("pathLength"));
        String dash = arc.getAttribute("stroke-dasharray");
        return Double.parseDouble(dash.trim().split("[ ,]+")[0]);
    }

    private long dashboardRequests() {
        return requests.stream().filter(r -> r.startsWith("GET " + url("/api/dashboard"))).count();
    }

    // @spec DASH-UI-001
    @Test
    void sectionsComeBelowTheLinksInOrder() {
        Member[] p = {member("Layout Me"), member("Layout Partner")};
        spouses(p[0], p[1]);
        openDashboard(p[0]);
        assertThat(page.locator("#dash-range .dash-range")).hasText(new String[] {"All time", "Last year", "Last month", "Last week"});
        List<String> order = List.of("#groups-link", "#dash-range", "#totals", "#spouse-section", "#dash-groups-section", "#achievements-section");
        for (int i = 0; i + 1 < order.size(); i++) {
            Object before = page.evaluate("([a, b]) => !!(document.querySelector(a).compareDocumentPosition(document.querySelector(b)) "
                    + "& Node.DOCUMENT_POSITION_FOLLOWING)", List.of(order.get(i), order.get(i + 1)));
            assertEquals(true, before, order.get(i) + " is not before " + order.get(i + 1));
        }
        assertThat(page.locator("#spouse-section")).isVisible();
        assertThat(page.locator("#sign-out")).isVisible();
    }

    // @spec DASH-UI-001
    @Test
    void noSpouseSectionWithoutASpouseGroup() {
        openDashboard(member("Single Dashboard"));
        assertThat(page.locator("#spouse-section")).isHidden();
        assertThat(page.locator("#totals")).isVisible();
        assertThat(page.locator("#dash-groups-section")).isVisible();
    }

    // @spec DASH-UI-002, DASH-UI-003
    @Test
    void rangesAskFromTheRightDay() {
        Member me = member("Dash Range Picker");
        openDashboard(me);
        assertThat(page.locator(".dash-range[data-range=all]")).hasAttribute("aria-pressed", "true");
        assertTrue(requests.contains("GET " + url("/api/dashboard")), "the dashboard did not ask for all time: " + requests);
        for (Object[] c : new Object[][] {{"week", 6}, {"month", 29}, {"year", 364}}) {
            page.locator(".dash-range[data-range=" + c[0] + "]").click();
            String wanted = "GET " + url("/api/dashboard?from=" + browserDate((Integer) c[1]));
            page.waitForCondition(() -> requests.contains(wanted));
            assertThat(page.locator(".dash-range[data-range=" + c[0] + "]")).hasAttribute("aria-pressed", "true");
            assertThat(page.locator(".dash-range[data-range=all]")).hasAttribute("aria-pressed", "false");
        }
        long before = requests.stream().filter(r -> r.equals("GET " + url("/api/dashboard"))).count();
        page.locator(".dash-range[data-range=all]").click();
        page.waitForCondition(() -> requests.stream().filter(r -> r.equals("GET " + url("/api/dashboard"))).count() > before);
    }

    // @spec DASH-UI-002, DASH-UI-003
    @Test
    void rangeRedrawsAndResetsWhenTheDashboardOpensAgain() {
        Member me = member("Dash Redraw Me");
        Member pal = member("Dash Redraw Pal");
        befriend(me, pal);
        confirmed(me, pal, 10, daysAgo(20));
        confirmed(me, pal, 3);
        openDashboard(me);
        assertThat(page.locator("#points-donut .donut-label")).hasText("13 given · 0 received");
        page.locator(".dash-range[data-range=week]").click();
        assertThat(page.locator("#points-donut .donut-label")).hasText("3 given · 0 received");
        page.locator("#friends-link").click();
        assertThat(page.locator("#friends")).isVisible();
        page.locator("h1 a").click();
        assertThat(page.locator(".dash-range[data-range=all]")).hasAttribute("aria-pressed", "true");
        assertThat(page.locator("#points-donut .donut-label")).hasText("13 given · 0 received");
    }

    // @spec DASH-UI-004
    @Test
    void totalsDonuts() {
        Member me = member("Donut Me");
        Member pal = member("Donut Pal");
        befriend(me, pal);
        confirmed(me, pal, 30);
        confirmed(me, pal, 30);
        confirmed(me, pal, 30);
        confirmed(pal, me, 30);
        openDashboard(me);
        assertThat(page.locator("#points-donut .donut-label")).hasText("90 given · 30 received");
        assertThat(page.locator("#deeds-donut .donut-label")).hasText("3 given · 1 received");
        page.waitForTimeout(1200);
        assertEquals(75.0, share(page.locator("#points-donut circle.given")), 0.01);
        assertEquals(25.0, share(page.locator("#points-donut circle.received")), 0.01);
        assertEquals(75.0, share(page.locator("#deeds-donut circle.given")), 0.01);
        String secondary = brandColour("--brand-secondary");
        String accent = brandColour("--brand-accent");
        assertEquals(secondary, page.locator("#points-donut circle.given").evaluate("e => getComputedStyle(e).stroke"));
        assertEquals(accent, page.locator("#points-donut circle.received").evaluate("e => getComputedStyle(e).stroke"));
    }

    // @spec DASH-UI-005
    @Test
    void emptyDonuts() {
        Member me = member("Empty Donut Me");
        Member partner = member("Empty Donut Partner");
        spouses(me, partner);
        openDashboard(me);
        for (String donut : List.of("#points-donut", "#deeds-donut", "#spouse-donut")) {
            assertThat(page.locator(donut + " .donut-label")).hasText("No deeds yet");
            assertEquals(0.0, share(page.locator(donut + " circle.given")), 0.001);
            assertEquals(0.0, share(page.locator(donut + " circle.received")), 0.001);
        }
    }

    // @spec DASH-UI-006
    @Test
    void spouseDonutAndBalance() {
        Member me = member("Spouse Dash Me");
        Member partner = member("Spouse Dash Sam");
        spouses(me, partner);
        confirmed(me, partner, 40);
        confirmed(partner, me, 28);
        openDashboard(me);
        assertThat(page.locator("#spouse-name")).hasText("Spouse Dash Sam");
        assertThat(page.locator("#spouse-balance-text")).hasText("You're 12 ahead");
        page.waitForTimeout(1200);
        assertEquals(40.0 / 68 * 100, share(page.locator("#spouse-donut circle.given")), 0.01);
        assertEquals(brandColour("--brand-secondary"), page.locator("#spouse-donut circle.given").evaluate("e => getComputedStyle(e).stroke"));
        assertEquals(brandColour("--brand-accent"), page.locator("#spouse-donut circle.received").evaluate("e => getComputedStyle(e).stroke"));
    }

    // @spec DASH-UI-007
    @Test
    void runningBalanceLine() {
        Member me = member("Line Dash Me");
        Member partner = member("Line Dash Partner");
        spouses(me, partner);
        confirmed(me, partner, 10, daysAgo(20));
        confirmed(partner, me, 4, daysAgo(8));
        openDashboard(me);
        Locator line = page.locator("#balance-line polyline.balance");
        assertThat(line).hasCount(1);
        String[] points = line.getAttribute("points").trim().split("\\s+");
        assertEquals(4, points.length, "start, two days with deeds, and today: " + String.join(" ", points));
        assertTrue(page.locator("#balance-line line.zero").getAttribute("stroke-dasharray") != null, "the zero line is not dashed");
        assertThat(page.locator("#balance-line .first-day")).hasText(daysAgo(20).toString());
        assertThat(page.locator("#balance-line .last-day")).hasText(browserDate(0));
        assertThat(page.locator("#line-empty")).isHidden();

        page.locator(".dash-range[data-range=month]").click();
        assertThat(page.locator("#balance-line .first-day")).hasText(browserDate(29));
    }

    // @spec DASH-UI-008
    @Test
    void emptyLine() {
        Member me = member("Flat Line Me");
        Member partner = member("Flat Line Partner");
        spouses(me, partner);
        openDashboard(me);
        assertThat(page.locator("#line-empty")).hasText("No deeds between you in this range");
        assertThat(page.locator("#balance-line .first-day, #balance-line .last-day")).hasCount(0);
        String points = page.locator("#balance-line polyline.balance").getAttribute("points").trim();
        Set<String> ys = new HashSet<>();
        for (String pt : points.split("\\s+")) {
            ys.add(pt.split(",")[1]);
        }
        assertEquals(1, ys.size(), "the empty line is not flat: " + points);
    }

    // @spec DASH-UI-009
    @Test
    void groupCards() {
        servePictures();
        Member me = memberWithPicture("Card Me");
        Member a = memberWithPicture("Card Alpha");
        Member b = memberWithPicture("Card Beta");
        Member c = memberWithPicture("Card Gamma");
        long g = group(a, "Card Club");
        join(a, g, b);
        join(a, g, c);
        join(a, g, me);
        befriend(b, c);
        befriend(me, b);
        confirmed(a, b, 30);
        confirmed(b, c, 20);
        confirmed(c, b, 10);
        confirmed(me, b, 5);
        openDashboard(me);
        Locator card = page.locator("#dash-groups > li[data-group-id='" + g + "']");
        assertThat(card.locator("a.group-link")).hasText("Card Club");
        assertEquals("/groups/" + g, card.locator("a.group-link").getAttribute("href"));
        Locator rows = card.locator(".board-row");
        assertThat(rows).hasCount(4);
        assertEquals(String.valueOf(a.id()), rows.nth(0).getAttribute("data-user-id"));
        assertThat(rows.nth(0).locator(".rank")).hasText("1");
        assertThat(rows.nth(0).locator(".name")).hasText("Card Alpha");
        assertThat(rows.nth(0).locator(".points")).containsText("30");
        assertThat(rows.nth(0).locator("img")).hasCount(1);
        assertThat(card.locator(".gap")).hasCount(1);
        assertEquals(String.valueOf(me.id()), rows.nth(3).getAttribute("data-user-id"));
        assertThat(rows.nth(3).locator(".rank")).hasText("4");
        Object gapBeforeMe = card.locator(".gap").evaluate("(gap, row) => !!(gap.compareDocumentPosition(row) & Node.DOCUMENT_POSITION_FOLLOWING)",
                rows.nth(3).elementHandle());
        assertEquals(true, gapBeforeMe);
    }

    // @spec DASH-UI-009
    @Test
    void noGapWhenIAmInTheTopThree() {
        Member me = member("Top Card Me");
        group(me, "Top Card");
        openDashboard(me);
        assertThat(page.locator("#dash-groups .board-row")).hasCount(1);
        assertThat(page.locator("#dash-groups .gap")).hasCount(0);
        assertThat(page.locator("#dash-groups .board-row img")).hasCount(0);
    }

    // @spec DASH-UI-010
    @Test
    void noGroups() {
        openDashboard(member("Groupless"));
        assertThat(page.locator("#no-dash-groups")).containsText("You're not in any groups yet");
        assertEquals("/groups", page.locator("#no-dash-groups a").getAttribute("href"));
    }

    // @spec DASH-UI-011
    @Test
    void chartsHaveTextAlternatives() {
        Member me = member("Alt Me");
        Member partner = member("Alt Sam");
        spouses(me, partner);
        confirmed(me, partner, 40);
        confirmed(partner, me, 28);
        openDashboard(me);
        assertThat(page.locator("#points-donut svg")).hasAttribute("role", "img");
        assertThat(page.locator("#points-donut svg")).hasAttribute("aria-label", "Points: 40 given, 28 received");
        assertThat(page.locator("#deeds-donut svg")).hasAttribute("aria-label", "Deeds: 1 given, 1 received");
        assertThat(page.locator("#spouse-donut svg")).hasAttribute("aria-label", "Points with Alt Sam: you 40, Alt Sam 28");
        assertThat(page.locator("#balance-line")).hasAttribute("role", "img");
        assertThat(page.locator("#balance-line")).hasAttribute("aria-label", "Running balance with Alt Sam: You're 12 ahead");
    }

    // @spec DASH-UI-012
    @Test
    void chartsAnimate() {
        Member me = member("Animated Me");
        Member pal = member("Animated Pal");
        befriend(me, pal);
        confirmed(me, pal, 10);
        signInInPage(me.facebook());
        page.waitForFunction("() => document.getAnimations().length > 0");
        page.waitForFunction("() => document.getAnimations().every(a => a.playState === 'finished')", null,
                new com.microsoft.playwright.Page.WaitForFunctionOptions().setTimeout(3000));
        page.locator(".dash-range[data-range=week]").click();
        page.waitForFunction("() => document.getAnimations().some(a => a.playState === 'running')");
    }

    // @spec DASH-UI-012
    @Test
    void noAnimationWhenReducedMotionIsAsked() {
        context.close();
        context = chrome.newContext(new NewContextOptions().setReducedMotion(ReducedMotion.REDUCE));
        page = context.newPage();
        page.onRequest(r -> requests.add(r.method() + " " + r.url()));
        Member me = member("Still Me");
        Member pal = member("Still Pal");
        befriend(me, pal);
        confirmed(me, pal, 10);
        confirmed(pal, me, 10);
        openDashboard(me);
        assertEquals(0, ((Number) page.evaluate("() => document.getAnimations().length")).intValue());
        assertEquals(50.0, share(page.locator("#points-donut circle.given")), 0.01);
    }

    // @spec DASH-UI-013
    @Test
    void donutsSideBySideOnAPhone() {
        page.setViewportSize(375, 800);
        openDashboard(member("Phone Dash"));
        var points = page.locator("#points-donut").boundingBox();
        var deeds = page.locator("#deeds-donut").boundingBox();
        assertTrue(Math.abs(points.y - deeds.y) < 2, "the donuts are not side by side");
        assertTrue(deeds.x >= points.x + points.width - 1, "the deeds donut is not beside the points donut");
        assertEquals(true, page.evaluate("() => document.documentElement.scrollWidth <= document.documentElement.clientWidth"));
    }

    // @spec DASH-UI-014
    @Test
    void namesAreText() {
        Member me = member("<img src=x onerror=alert(1)> Me");
        Member partner = member("<b>Partner</b>");
        spouses(me, partner);
        group(me, "<img src=y onerror=alert(2)> Club");
        openDashboard(me);
        assertThat(page.locator("#spouse-name")).hasText("<b>Partner</b>");
        assertThat(page.locator("#dash-groups a.group-link")).hasText("<img src=y onerror=alert(2)> Club");
        assertThat(page.locator("#dash-groups .name")).hasText("<img src=x onerror=alert(1)> Me");
        assertThat(page.locator("#dashboard img[src=x], #dashboard img[src=y], #dashboard b")).hasCount(0);
    }

    // @spec DASH-UI-015
    @Test
    void failedRequestKeepsTheHomeViewAndDoesNotLoop() {
        Member me = member("Failing Dash");
        page.route("**/api/dashboard**", r -> r.fulfill(new Route.FulfillOptions().setStatus(500)
                .setContentType("application/json").setBody("{\"error\":\"internal_error\"}")));
        signInInPage(me.facebook());
        assertThat(page.locator("#message")).hasText("That didn't work. Please try again.");
        assertThat(page.locator("#display-name")).hasText("Failing Dash");
        assertThat(page.locator("#sign-out")).isVisible();
        assertThat(page.locator("#deeds-link")).isVisible();
        page.waitForTimeout(1500);
        assertEquals(1, dashboardRequests(), "the dashboard asked again by itself");
        page.locator(".dash-range[data-range=week]").click();
        page.waitForCondition(() -> dashboardRequests() == 2);
    }

    // @spec DASH-UI-016
    @Test
    void figuresArePlainDigits() {
        Member me = member("Big Giver");
        Member pal = member("Big Receiver");
        for (int i = 0; i < 12; i++) {
            jdbc.update("INSERT INTO deeds (creator_id, other_id, creator_did_it, description, points, happened_on, status, created_at, changed_at) "
                    + "VALUES (?, ?, true, 'Big', 100, current_date, 'confirmed', now(), now())", me.id(), pal.id());
        }
        openDashboard(me);
        assertThat(page.locator("#points-donut .donut-label")).hasText("1200 given · 0 received");
    }

    // @spec WEB-PAGE-004
    @Test
    void onlyPicturesOfPeopleShownComeFromOtherSites() {
        servePictures();
        Member me = memberWithPicture("Picture Me");
        Member mate = memberWithPicture("Picture Mate");
        long g = group(me, "Picture Club");
        join(me, g, mate);
        signInInPage(me.facebook());
        assertThat(page.locator("#dash-groups .board-row")).hasCount(2);
        page.waitForTimeout(500);
        Set<String> allowed = Set.of(me.facebook().pictureUrl(), mate.facebook().pictureUrl());
        List<String> foreign = requests.stream()
                .map(r -> r.substring(r.indexOf(' ') + 1))
                .filter(u -> !u.startsWith(url("")))
                .filter(u -> !java.net.URI.create(u).getPath().endsWith("/dialog/oauth"))
                .distinct().toList();
        assertTrue(allowed.containsAll(foreign), "fetched from other origins: " + foreign);
        assertTrue(foreign.contains(mate.facebook().pictureUrl()), "the group member's picture was not shown");
    }
}
