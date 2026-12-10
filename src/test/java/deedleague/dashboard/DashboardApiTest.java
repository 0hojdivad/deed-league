package deedleague.dashboard;

import deedleague.groups.GroupTest;
import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code GET /api/dashboard}.
 *
 * <p>Contract (dashboard design, API): {@code {"totals": {"pointsGiven", "pointsReceived",
 * "deedsGiven", "deedsReceived"}, "spouse": null | {"partner", "mine", "theirs", "line": [{"day",
 * "balance"}]}, "groups": [{"id", "name", "memberCount", "top": [rows], "me": row | null}]}}, rows as
 * the group leaderboard gives them.
 */
class DashboardApiTest extends GroupTest {

    private static Browser.Response get(Member m, String from) {
        return m.http().get("/api/dashboard" + (from == null ? "" : "?from=" + from));
    }

    private static Map<String, Object> dashboard(Member m, String from) {
        Browser.Response r = get(m, from);
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    private static List<Integer> totals(Member m, String from) {
        Map<String, Object> t = Json.object(dashboard(m, from).get("totals"));
        return List.of(n(t.get("pointsGiven")), n(t.get("pointsReceived")), n(t.get("deedsGiven")), n(t.get("deedsReceived")));
    }

    private static int n(Object o) {
        return ((Number) o).intValue();
    }

    private Member[] pair(String a, String b) {
        Member x = member(a);
        Member y = member(b);
        befriend(x, y);
        return new Member[] {x, y};
    }

    // @spec DASH-API-001, DASH-TOT-001
    @Test
    void totalsOfGivenAndReceived() {
        Member me = member("Dash Totals Me");
        Member a = member("Dash Totals A");
        Member b = member("Dash Totals B");
        befriend(me, a);
        befriend(me, b);
        befriend(a, b);
        confirmedDeed(me, a, 10);
        confirmedDeed(me, b, 20);
        confirmedDeed(a, me, 7);
        confirmedDeed(a, b, 50);
        Map<String, Object> d = dashboard(me, null);
        assertEquals(Set.of("totals", "spouse", "groups"), d.keySet());
        assertEquals(Set.of("pointsGiven", "pointsReceived", "deedsGiven", "deedsReceived"), Json.object(d.get("totals")).keySet());
        assertEquals(List.of(30, 7, 2, 1), totals(me, null));
        assertEquals(List.of(57, 10, 2, 1), totals(a, null));
    }

    // @spec DASH-API-002
    @Test
    void fromCountsOnlyDeedsOnOrAfterThatDay() {
        Member[] p = pair("Dash Range Me", "Dash Range Pal");
        confirmedDeed(p[0], p[1], 1, daysAgo(20));
        confirmedDeed(p[0], p[1], 2, daysAgo(6));
        confirmedDeed(p[1], p[0], 4, daysAgo(0));
        assertEquals(List.of(3, 4, 2, 1), totals(p[0], null));
        assertEquals(List.of(2, 4, 1, 1), totals(p[0], daysAgo(6).toString()));
        assertEquals(List.of(0, 4, 0, 1), totals(p[0], daysAgo(5).toString()));
    }

    // @spec DASH-API-003
    @Test
    void badFromIsRefused() {
        Member me = member("Dash Bad Range");
        for (String bad : List.of("2026-02-30", "last-week", "2026-1-5", "")) {
            assertError(400, "invalid_range", get(me, bad));
        }
    }

    // @spec DASH-API-004
    @Test
    void onlyConfirmedDeedsCount() {
        Member[] p = pair("Dash Status Me", "Dash Status Pal");
        String today = today();
        post(p[0], "/api/deeds", "{\"friendId\":" + p[1].id() + ",\"iDidIt\":true,\"description\":\"Pending\",\"points\":90,\"happenedOn\":\"" + today + "\"}");
        long declined = Json.id(Json.object(post(p[0], "/api/deeds", "{\"friendId\":" + p[1].id()
                + ",\"iDidIt\":true,\"description\":\"No\",\"points\":80,\"happenedOn\":\"" + today + "\"}").body()).get("id"));
        post(p[1], "/api/deeds/" + declined + "/decline", null);
        long withdrawn = Json.id(Json.object(post(p[0], "/api/deeds", "{\"friendId\":" + p[1].id()
                + ",\"iDidIt\":true,\"description\":\"Oops\",\"points\":70,\"happenedOn\":\"" + today + "\"}").body()).get("id"));
        post(p[0], "/api/deeds/" + withdrawn + "/withdraw", null);
        long asked = confirmedDeed(p[0], p[1], 10);
        post(p[0], "/api/deeds/" + asked + "/removal", null);
        long removed = confirmedDeed(p[0], p[1], 20);
        post(p[0], "/api/deeds/" + removed + "/removal", null);
        post(p[1], "/api/deeds/" + removed + "/removal/agree", null);
        assertEquals(List.of(10, 0, 1, 0), totals(p[0], null));
    }

    // @spec DASH-API-005, DASH-SPOUSE-002
    @Test
    void couplesDeedsCountInTotalsAndSpouse() {
        Member[] p = pair("Dash Couple Me", "Dash Couple Partner");
        confirmedDeed(p[0], p[1], 10);
        spouses(p[0], p[1]);
        confirmedDeed(p[0], p[1], 30);
        confirmedDeed(p[1], p[0], 5);
        assertEquals(List.of(40, 5, 2, 1), totals(p[0], null));
        Map<String, Object> s = Json.object(dashboard(p[0], null).get("spouse"));
        assertEquals(p[1].id(), Json.id(Json.object(s.get("partner")).get("id")));
        assertEquals(40, n(s.get("mine")), "deeds from before the spouse group count too");
        assertEquals(5, n(s.get("theirs")));
    }

    // @spec DASH-SPOUSE-001
    @Test
    void noSpouseGroupMeansNull() {
        Member me = member("Dash Single");
        Map<String, Object> d = dashboard(me, null);
        assertTrue(d.containsKey("spouse"));
        assertNull(d.get("spouse"));
    }

    // @spec DASH-SPOUSE-002
    @Test
    void spouseCountsOnlyDeedsBetweenThePartners() {
        Member[] p = pair("Dash Spouse Me", "Dash Spouse Partner");
        Member pal = member("Dash Spouse Pal");
        befriend(p[0], pal);
        spouses(p[0], p[1]);
        confirmedDeed(p[0], p[1], 12, daysAgo(10));
        confirmedDeed(p[1], p[0], 3, daysAgo(2));
        confirmedDeed(p[0], pal, 40);
        Map<String, Object> s = Json.object(dashboard(p[0], null).get("spouse"));
        assertEquals(Set.of("partner", "mine", "theirs", "line"), s.keySet());
        assertEquals(12, n(s.get("mine")));
        assertEquals(3, n(s.get("theirs")));
        Map<String, Object> recent = Json.object(dashboard(p[0], daysAgo(5).toString()).get("spouse"));
        assertEquals(0, n(recent.get("mine")));
        assertEquals(3, n(recent.get("theirs")));
    }

    // @spec DASH-SPOUSE-003
    @Test
    void runningBalanceLine() {
        Member[] p = pair("Dash Line Me", "Dash Line Partner");
        spouses(p[0], p[1]);
        confirmedDeed(p[0], p[1], 10, daysAgo(20));
        confirmedDeed(p[1], p[0], 4, daysAgo(8));
        confirmedDeed(p[0], p[1], 6, daysAgo(8));
        confirmedDeed(p[1], p[0], 30, daysAgo(1));
        List<Map<String, Object>> line = Json.array(Json.object(dashboard(p[0], null).get("spouse")).get("line"));
        assertEquals(List.of(daysAgo(20).toString(), daysAgo(8).toString(), daysAgo(1).toString()),
                line.stream().map(e -> e.get("day")).toList());
        assertEquals(List.of(10, 12, -18), line.stream().map(e -> n(e.get("balance"))).toList());
        List<Map<String, Object>> partners = Json.array(Json.object(dashboard(p[1], null).get("spouse")).get("line"));
        assertEquals(List.of(-10, -12, 18), partners.stream().map(e -> n(e.get("balance"))).toList());

        List<Map<String, Object>> recent = Json.array(Json.object(dashboard(p[0], daysAgo(10).toString()).get("spouse")).get("line"));
        assertEquals(List.of(2, -28), recent.stream().map(e -> n(e.get("balance"))).toList(), "the range's balance starts from zero");
        assertEquals(List.of(), Json.array(Json.object(dashboard(p[0], daysAgo(-1).toString()).get("spouse")).get("line")));
    }

    // @spec DASH-GRP-001
    @Test
    void oneEntryPerFriendsGroupInNameOrder() {
        Member me = member("Dash Groups Me");
        Member partner = member("Dash Groups Partner");
        long b = group(me, "beta club");
        long a = group(me, "Alpha Club");
        spouses(me, partner);
        Member host = member("Dash Groups Host");
        long hosted = group(host, "Charlie Club");
        join(host, hosted, me);
        List<Map<String, Object>> gs = Json.array(dashboard(me, null).get("groups"));
        assertEquals(List.of(a, b, hosted), gs.stream().map(g -> Json.id(g.get("id"))).toList());
        assertEquals(Set.of("id", "name", "memberCount", "top", "me"), gs.get(0).keySet());
        assertEquals("Alpha Club", gs.get(0).get("name"));
        assertEquals(2, n(gs.get(2).get("memberCount")));
    }

    // @spec DASH-GRP-002, DASH-GRP-003
    @Test
    void topThreeAndMyOwnRow() {
        Member me = member("Dash Board Me");
        Member a = member("Dash Board A");
        Member b = member("Dash Board B");
        Member c = member("Dash Board C");
        long g = group(a, "Dash Board");
        join(a, g, b);
        join(a, g, c);
        join(a, g, me);
        befriend(b, c);
        befriend(me, b);
        confirmedDeed(a, b, 30);
        confirmedDeed(b, c, 20, daysAgo(10));
        confirmedDeed(c, b, 10);
        confirmedDeed(me, b, 5);

        Map<String, Object> entry = Json.array(dashboard(me, null).get("groups")).get(0);
        List<Map<String, Object>> top = Json.array(entry.get("top"));
        Browser.Response board = leaderboard(me, g, null);
        assertEquals(Json.array(board.body()).subList(0, 3).toString(), top.toString(), "top is not the leaderboard's first three rows");
        Map<String, Object> mine = Json.object(entry.get("me"));
        assertEquals(me.id(), Json.id(Json.object(mine.get("member")).get("id")));
        assertEquals(4, n(mine.get("rank")));
        assertEquals(5, n(mine.get("points")));

        String from = daysAgo(5).toString();
        Map<String, Object> recent = Json.array(dashboard(me, from).get("groups")).get(0);
        assertEquals(Json.array(leaderboard(me, g, from).body()).subList(0, 3).toString(), Json.array(recent.get("top")).toString());
        assertNull(recent.get("me"), "my row is among the first three for the last five days");
        assertTrue(recent.containsKey("me"));
    }

    // @spec DASH-GRP-002
    @Test
    void smallGroupsGiveFewerRows() {
        Member me = member("Dash Small Me");
        group(me, "Just Me");
        Map<String, Object> entry = Json.array(dashboard(me, null).get("groups")).get(0);
        assertEquals(1, Json.array(entry.get("top")).size());
        assertNull(entry.get("me"));
    }
}
