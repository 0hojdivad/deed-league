package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** A friends group's leaderboard. */
class LeaderboardTest extends GroupTest {

    /** A group of the given people, the first being the owner, all friends with each other. */
    private long circle(String name, Member... people) {
        long g = group(people[0], name);
        for (int i = 1; i < people.length; i++) {
            join(people[0], g, people[i]);
        }
        for (int i = 1; i < people.length; i++) {
            for (int j = i + 1; j < people.length; j++) {
                if (!friendIds(people[i]).contains(people[j].id())) {
                    befriend(people[i], people[j]);
                }
            }
        }
        return g;
    }

    // @spec GRP-BOARD-001
    @Test
    void countsConfirmedDeedsBetweenMembers() {
        Member a = member("Board A");
        Member b = member("Board B");
        Member c = member("Board C");
        Member outsider = member("Board Outsider");
        long g = circle("Board", a, b, c);
        befriend(a, outsider);
        confirmedDeed(a, b, 10);
        confirmedDeed(a, c, 5);
        confirmedDeed(b, a, 7);
        confirmedDeed(a, outsider, 50);
        confirmedDeed(outsider, a, 40);
        post(a, "/api/deeds", "{\"friendId\":" + b.id() + ",\"iDidIt\":true,\"description\":\"Pending\",\"points\":90,\"happenedOn\":\"" + today() + "\"}");
        long declined = Json.id(Json.object(post(a, "/api/deeds", "{\"friendId\":" + c.id()
                + ",\"iDidIt\":true,\"description\":\"No\",\"points\":80,\"happenedOn\":\"" + today() + "\"}").body()).get("id"));
        post(c, "/api/deeds/" + declined + "/decline", null);

        Browser.Response r = leaderboard(b, g, null);
        assertEquals(200, r.status(), r.body());
        List<Map<String, Object>> rows = Json.array(r.body());
        assertEquals(Set.of("rank", "member", "points", "deeds"), rows.get(0).keySet());
        Map<Long, List<Integer>> byId = board(b, g, null);
        assertEquals(List.of(1, 15, 2), byId.get(a.id()));
        assertEquals(List.of(2, 7, 1), byId.get(b.id()));
        assertEquals(List.of(3, 0, 0), byId.get(c.id()));
        assertEquals(3, byId.size());
    }

    // @spec GRP-BOARD-001
    @Test
    void removalRequestsStillCountButRemovedDeedsDoNot() {
        Member a = member("Removal Board A");
        Member b = member("Removal Board B");
        long g = circle("Removal Board", a, b);
        long asked = confirmedDeed(a, b, 10);
        long removed = confirmedDeed(a, b, 20);
        post(a, "/api/deeds/" + asked + "/removal", null);
        post(a, "/api/deeds/" + removed + "/removal", null);
        post(b, "/api/deeds/" + removed + "/removal/agree", null);
        assertEquals(List.of(1, 10, 1), board(a, g, null).get(a.id()));
    }

    // @spec GRP-BOARD-001
    @Test
    void formerMembersDeedsDropOut() {
        Member a = member("Former Board A");
        Member b = member("Former Board B");
        Member c = member("Former Board C");
        long g = circle("Former Board", a, b, c);
        confirmedDeed(a, c, 10);
        confirmedDeed(c, a, 4);
        confirmedDeed(a, b, 3);
        leave(c, g);
        Map<Long, List<Integer>> rows = board(a, g, null);
        assertEquals(List.of(1, 3, 1), rows.get(a.id()));
        assertFalse(rows.containsKey(c.id()));
    }

    // @spec GRP-BOARD-002
    @Test
    void fromCountsOnlyDeedsOnOrAfterThatDay() {
        Member a = member("Range A");
        Member b = member("Range B");
        long g = circle("Range", a, b);
        confirmedDeed(a, b, 1, daysAgo(20));
        confirmedDeed(a, b, 2, daysAgo(6));
        confirmedDeed(a, b, 4, daysAgo(0));
        assertEquals(7, board(a, g, null).get(a.id()).get(1));
        assertEquals(6, board(a, g, daysAgo(6).toString()).get(a.id()).get(1));
        assertEquals(4, board(a, g, daysAgo(5).toString()).get(a.id()).get(1));
        assertEquals(1, board(a, g, daysAgo(5).toString()).get(a.id()).get(2));
        assertEquals(7, board(a, g, daysAgo(29).toString()).get(a.id()).get(1));
        assertEquals(0, board(a, g, daysAgo(-2).toString()).get(a.id()).get(1));
    }

    // @spec GRP-BOARD-003
    @Test
    void badFromIsRefused() {
        Member a = member("Bad Range");
        long g = group(a, "Bad Range");
        for (String bad : List.of("2026-02-30", "yesterday", "2026-1-5", "20260105", "")) {
            assertError(400, "invalid_range", leaderboard(a, g, bad));
        }
    }

    // @spec GRP-BOARD-004
    @Test
    void orderAndSharedRanks() {
        Member top = member("zz Top Scorer");
        Member tieB = member("Bea Tied");
        Member tieA = member("al Tied");
        Member last = member("Aaron Last");
        long g = circle("Ranks", top, tieB, tieA, last);
        confirmedDeed(top, last, 30);
        confirmedDeed(tieB, last, 10);
        confirmedDeed(tieA, last, 10);
        Browser.Response r = leaderboard(last, g, null);
        List<Map<String, Object>> rows = Json.array(r.body());
        assertEquals(List.of(top.id(), tieA.id(), tieB.id(), last.id()),
                rows.stream().map(row -> Json.id(Json.object(row.get("member")).get("id"))).toList());
        assertEquals(List.of(1, 2, 2, 4), rows.stream().map(row -> ((Number) row.get("rank")).intValue()).toList());
    }

    // @spec GRP-BOARD-005
    @Test
    void deedsFromBeforeJoiningCount() {
        Member a = member("Early A");
        Member b = member("Early B");
        befriend(a, b);
        confirmedDeed(a, b, 12, daysAgo(10));
        long g = group(a, "Late Group");
        join(a, g, b);
        assertEquals(12, board(b, g, null).get(a.id()).get(1));
    }

    // @spec GRP-BOARD-006
    @Test
    void onlyTotalsAreShown() {
        Member a = member("Totals A");
        Member b = member("Totals B");
        long g = circle("Totals", a, b);
        post(a, "/api/deeds", "{\"friendId\":" + b.id() + ",\"iDidIt\":true,\"description\":\"Secret errand xyzzy\",\"points\":9,\"happenedOn\":\""
                + today() + "\"}");
        confirmedDeed(a, b, 9);
        String all = leaderboard(b, g, null).body() + groupOf(b, g) + groups(b) + b.http().get("/api/groups/" + g + "/suggestions").body();
        assertFalse(all.contains("xyzzy"), "a deed's description appears in a groups answer");
        assertFalse(all.contains("Helped out"), "a deed's description appears in a groups answer");
        assertFalse(all.contains("description"), "a groups answer has a description field");
        assertFalse(all.contains("happenedOn"), "a groups answer lists deeds");
    }
}
