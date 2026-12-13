package deedleague.achievements;

import deedleague.groups.GroupTest;
import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code GET /api/achievements} and {@code POST /api/achievements/seen}.
 *
 * <p>Contract (achievements design, API): each achievement is {@code {"key", "name", "emoji",
 * "description", "earnedAt", "new", "progress"}}, {@code progress} being {@code {"current",
 * "target"}} or null. Tests read and set {@code achievements (user_id, key, earned_at, seen_at)}.
 * Deeds older than the app accepts are written straight to {@code deeds}.
 */
class AchievementsApiTest extends GroupTest {

    static final List<String> KEYS = List.of("first-good-deed", "first-thanks", "helping-hand", "good-egg", "legend", "regular",
            "stalwart", "centurion", "on-a-roll", "unstoppable", "spreading-kindness", "big-hearted", "top-of-the-table", "sweethearts");

    private static List<Map<String, Object>> achievements(Member m) {
        Browser.Response r = m.http().get("/api/achievements");
        assertEquals(200, r.status(), r.body());
        return Json.array(r.body());
    }

    private static Set<String> earned(Member m) {
        Set<String> out = new java.util.TreeSet<>();
        for (Map<String, Object> a : achievements(m)) {
            if (a.get("earnedAt") != null) {
                out.add((String) a.get("key"));
            }
        }
        return out;
    }

    private static Map<String, Object> one(Member m, String key) {
        return achievements(m).stream().filter(a -> key.equals(a.get("key"))).findFirst().orElseThrow();
    }

    /** A confirmed deed written straight to the database, on any day. */
    private long deed(Member doer, Member recipient, int points, LocalDate day, boolean couple) {
        return jdbc.queryForObject("""
                INSERT INTO deeds (creator_id, other_id, creator_did_it, description, points, happened_on, status, created_at,
                                   changed_at, decided_at, couple_deed)
                VALUES (?, ?, true, 'Helped', ?, ?, 'confirmed', now(), now(), now(), ?) RETURNING id
                """, Long.class, doer.id(), recipient.id(), points, day, couple);
    }

    private long deed(Member doer, Member recipient, int points, LocalDate day) {
        return deed(doer, recipient, points, day, false);
    }

    private static LocalDate utcToday() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** A day in the month before last month, so it has certainly ended. */
    private static LocalDate monthBeforeLast(int dayOfMonth) {
        return utcToday().minusMonths(2).withDayOfMonth(dayOfMonth);
    }

    private Member[] pair(String a, String b) {
        Member x = member(a);
        Member y = member(b);
        befriend(x, y);
        return new Member[] {x, y};
    }

    // @spec ACH-CAT-001
    @Test
    void theFourteenInCatalogueOrder() {
        List<Map<String, Object>> all = achievements(member("Catalogue Reader"));
        assertEquals(KEYS, all.stream().map(a -> a.get("key")).toList());
        assertEquals(Set.of("key", "name", "emoji", "description", "earnedAt", "new", "progress"), all.get(0).keySet());
        List<List<String>> expected = List.of(
                List.of("First good deed", "🌱", "Do your first good deed"),
                List.of("First thanks", "💌", "Receive your first good deed"),
                List.of("Helping hand", "🤝", "Give 100 points"),
                List.of("Good egg", "🥚", "Give 500 points"),
                List.of("Legend", "🏆", "Give 1000 points"),
                List.of("Regular", "⭐", "Do 10 good deeds"),
                List.of("Stalwart", "💪", "Do 50 good deeds"),
                List.of("Centurion", "💯", "Do 100 good deeds"),
                List.of("On a roll", "🔥", "Do a good deed every week for 4 weeks"),
                List.of("Unstoppable", "🚀", "Do a good deed every week for 12 weeks"),
                List.of("Spreading kindness", "🌈", "Do good deeds for 5 different people"),
                List.of("Big-hearted", "❤️", "Do a single good deed worth 100 points"),
                List.of("Top of the table", "👑", "Come top of a group's table for a month"),
                List.of("Sweethearts", "💞", "Do 10 good deeds for your partner"));
        for (int i = 0; i < KEYS.size(); i++) {
            Map<String, Object> a = all.get(i);
            assertEquals(expected.get(i), List.of(a.get("name"), a.get("emoji"), a.get("description")), KEYS.get(i));
            assertNull(a.get("earnedAt"));
            assertEquals(false, a.get("new"));
        }
    }

    // @spec ACH-EARN-001
    @Test
    void firsts() {
        Member[] p = pair("Firsts Doer", "Firsts Recipient");
        post(p[0], "/api/deeds", "{\"friendId\":" + p[1].id() + ",\"iDidIt\":true,\"description\":\"Pending\",\"points\":5,\"happenedOn\":\""
                + utcToday() + "\"}");
        assertEquals(Set.of(), earned(p[0]), "a pending deed earned something");
        confirmedDeed(p[0], p[1], 5);
        assertEquals(Set.of("first-good-deed"), earned(p[0]));
        assertEquals(Set.of("first-thanks"), earned(p[1]));
    }

    // @spec ACH-EARN-002
    @Test
    void pointsGiven() {
        Member[] p = pair("Points Giver", "Points Taker");
        deed(p[0], p[1], 99, utcToday());
        assertFalse(earned(p[0]).contains("helping-hand"));
        deed(p[0], p[1], 1, utcToday());
        assertTrue(earned(p[0]).contains("helping-hand"));
        for (int i = 0; i < 4; i++) {
            deed(p[0], p[1], 100, utcToday());
        }
        assertTrue(earned(p[0]).contains("good-egg"), "500 points");
        assertFalse(earned(p[0]).contains("legend"));
        for (int i = 0; i < 5; i++) {
            deed(p[0], p[1], 100, utcToday());
        }
        assertTrue(earned(p[0]).contains("legend"), "1000 points");
        assertFalse(earned(p[1]).contains("helping-hand"), "points received earned a giving achievement");
    }

    // @spec ACH-EARN-003
    @Test
    void deedsDone() {
        Member[] p = pair("Deeds Doer", "Deeds Helped");
        for (int i = 0; i < 9; i++) {
            deed(p[0], p[1], 1, utcToday());
        }
        assertFalse(earned(p[0]).contains("regular"));
        deed(p[0], p[1], 1, utcToday());
        assertTrue(earned(p[0]).contains("regular"));
        for (int i = 0; i < 40; i++) {
            deed(p[0], p[1], 1, utcToday());
        }
        assertTrue(earned(p[0]).contains("stalwart"));
        assertFalse(earned(p[0]).contains("centurion"));
        for (int i = 0; i < 50; i++) {
            deed(p[0], p[1], 1, utcToday());
        }
        assertTrue(earned(p[0]).contains("centurion"));
    }

    // @spec ACH-EARN-004
    @Test
    void weeklyStreaks() {
        Member[] p = pair("Streak Keeper", "Streak Friend");
        LocalDate monday = utcToday().minusWeeks(40).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        // Weeks 0, 1, 2 (Sunday of week 2), a gap at week 3, then week 4.
        deed(p[0], p[1], 1, monday);
        deed(p[0], p[1], 1, monday.plusWeeks(1).plusDays(3));
        deed(p[0], p[1], 1, monday.plusWeeks(2).plusDays(6));
        deed(p[0], p[1], 1, monday.plusWeeks(4));
        assertFalse(earned(p[0]).contains("on-a-roll"), "a gap week did not break the run");
        assertEquals(Map.of("current", 3, "target", 4), one(p[0], "on-a-roll").get("progress"));
        deed(p[0], p[1], 1, monday.plusWeeks(3).plusDays(6));
        assertTrue(earned(p[0]).contains("on-a-roll"));
        assertFalse(earned(p[0]).contains("unstoppable"));
        for (int w = 5; w < 12; w++) {
            deed(p[0], p[1], 1, monday.plusWeeks(w).plusDays(w % 7));
        }
        assertTrue(earned(p[0]).contains("unstoppable"), "12 weeks in a row, long ago");
    }

    // @spec ACH-EARN-005
    @Test
    void fiveDifferentPeople() {
        Member me = member("Kindness Spreader");
        List<Member> helped = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Member m = member("Kindness Helped " + i);
            befriend(me, m);
            helped.add(m);
        }
        for (int i = 0; i < 4; i++) {
            deed(me, helped.get(i), 1, utcToday());
            deed(me, helped.get(i), 1, utcToday());
        }
        assertFalse(earned(me).contains("spreading-kindness"));
        assertEquals(Map.of("current", 4, "target", 5), one(me, "spreading-kindness").get("progress"));
        delete(me, "/api/friends/" + helped.get(0).id());
        deed(me, helped.get(4), 1, utcToday());
        assertTrue(earned(me).contains("spreading-kindness"), "a former friend stopped counting");
    }

    // @spec ACH-EARN-006
    @Test
    void oneDeedWorthAHundred() {
        Member[] p = pair("Big Heart", "Big Heart Friend");
        deed(p[0], p[1], 99, utcToday());
        deed(p[0], p[1], 99, utcToday());
        assertFalse(earned(p[0]).contains("big-hearted"));
        deed(p[0], p[1], 100, utcToday());
        assertTrue(earned(p[0]).contains("big-hearted"));
    }

    // @spec ACH-EARN-007
    @Test
    void topOfTheTableForAFinishedMonth() {
        Member a = member("Table Alpha");
        Member b = member("Table Beta");
        Member c = member("Table Gamma");
        long g = group(a, "Table Group");
        join(a, g, b);
        join(a, g, c);
        befriend(b, c);
        deed(b, a, 30, monthBeforeLast(10));
        deed(a, c, 20, monthBeforeLast(12));
        deed(c, b, 5, monthBeforeLast(14));
        assertTrue(earned(b).contains("top-of-the-table"));
        assertFalse(earned(a).contains("top-of-the-table"));
        assertFalse(earned(c).contains("top-of-the-table"));
        assertNull(one(a, "top-of-the-table").get("progress"));
    }

    // @spec ACH-EARN-007
    @Test
    void tiedLeadersBothWinAndZeroWinsNothing() {
        Member a = member("Tie Alpha");
        Member b = member("Tie Beta");
        Member c = member("Tie Gamma");
        long g = group(a, "Tie Group");
        join(a, g, b);
        join(a, g, c);
        deed(a, b, 10, monthBeforeLast(3));
        deed(b, a, 10, monthBeforeLast(4));
        assertTrue(earned(a).contains("top-of-the-table"));
        assertTrue(earned(b).contains("top-of-the-table"));
        assertFalse(earned(c).contains("top-of-the-table"), "zero points won");
    }

    // @spec ACH-EARN-007
    @Test
    void notThisMonthNorSmallGroupsNorCouplesNorFormerMembers() {
        Member a = member("Not Top Alpha");
        Member b = member("Not Top Beta");
        long pairGroup = group(a, "Just Two");
        join(a, pairGroup, b);
        deed(a, b, 50, monthBeforeLast(5));
        assertFalse(earned(a).contains("top-of-the-table"), "a group of two");

        Member x = member("Month Alpha");
        Member y = member("Month Beta");
        Member z = member("Month Gamma");
        long g = group(x, "This Month");
        join(x, g, y);
        join(x, g, z);
        deed(x, y, 50, utcToday().withDayOfMonth(1));
        assertFalse(earned(x).contains("top-of-the-table"), "the current month counted");

        Member p = member("Couple Alpha");
        Member q = member("Couple Beta");
        Member r = member("Couple Gamma");
        Member gone = member("Couple Gone");
        long cg = group(p, "Couple Table");
        join(p, cg, q);
        join(p, cg, r);
        join(p, cg, gone);
        deed(p, q, 80, monthBeforeLast(6), true);
        deed(r, p, 5, monthBeforeLast(7));
        deed(gone, p, 90, monthBeforeLast(8));
        leave(gone, cg);
        assertFalse(earned(p).contains("top-of-the-table"), "a couple's deed counted");
        assertTrue(earned(r).contains("top-of-the-table"));
        assertFalse(earned(gone).contains("top-of-the-table"), "a former member won");
    }

    // @spec ACH-EARN-008
    @Test
    void tenCouplesDeeds() {
        Member[] p = pair("Sweet One", "Sweet Two");
        for (int i = 0; i < 9; i++) {
            deed(p[0], p[1], 1, utcToday(), true);
        }
        deed(p[0], p[1], 1, utcToday(), false);
        assertFalse(earned(p[0]).contains("sweethearts"));
        assertEquals(Map.of("current", 9, "target", 10), one(p[0], "sweethearts").get("progress"));
        deed(p[0], p[1], 1, utcToday(), true);
        assertTrue(earned(p[0]).contains("sweethearts"));
    }

    // @spec ACH-REC-001
    @Test
    void earnedWhenAskedAndNew() {
        Member[] p = pair("Recorded Me", "Recorded Friend");
        deed(p[0], p[1], 5, utcToday().minusDays(100));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM achievements WHERE user_id = ?", Integer.class, p[0].id()));
        java.time.Instant before = java.time.Instant.now().minusSeconds(2);
        Map<String, Object> first = one(p[0], "first-good-deed");
        assertNotNull(first.get("earnedAt"));
        java.time.Instant at = java.time.Instant.parse((String) first.get("earnedAt"));
        assertTrue(!at.isBefore(before) && !at.isAfter(java.time.Instant.now().plusSeconds(2)), "earned at " + at + ", not when asked");
        assertEquals(true, first.get("new"));
        assertEquals(first.get("earnedAt"), one(p[0], "first-good-deed").get("earnedAt"), "asking again changed when it was earned");
    }

    // @spec ACH-REC-002
    @Test
    void neverTakenAway() {
        Member[] p = pair("Keeper", "Keeper Friend");
        long d = confirmedDeed(p[0], p[1], 100);
        assertTrue(earned(p[0]).containsAll(Set.of("first-good-deed", "helping-hand", "big-hearted")));
        post(p[0], "/api/deeds/" + d + "/removal", null);
        post(p[1], "/api/deeds/" + d + "/removal/agree", null);
        assertTrue(earned(p[0]).containsAll(Set.of("first-good-deed", "helping-hand", "big-hearted")), "a removed deed took a badge");
    }

    // @spec ACH-REC-003
    @Test
    void recordedOnceEvenWhenAskedAtTheSameMoment() throws Exception {
        Member[] p = pair("Racing Earner", "Racing Friend");
        deed(p[0], p[1], 100, utcToday());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Browser.Response>> jobs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                jobs.add(() -> p[0].http().get("/api/achievements"));
            }
            for (Future<Browser.Response> f : pool.invokeAll(jobs)) {
                assertEquals(200, f.get().status(), f.get().body());
            }
        } finally {
            pool.shutdown();
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM achievements WHERE user_id = ? AND key = 'big-hearted'",
                Integer.class, p[0].id()));
    }

    // @spec ACH-API-001
    @Test
    void earnedFirstNewestFirstThenCatalogue() {
        Member[] p = pair("Order Me", "Order Friend");
        deed(p[0], p[1], 100, utcToday());
        achievements(p[0]);
        jdbc.update("UPDATE achievements SET earned_at = '2026-01-01T00:00:00Z' WHERE user_id = ? AND key = 'big-hearted'", p[0].id());
        jdbc.update("UPDATE achievements SET earned_at = '2026-02-01T00:00:00Z' WHERE user_id = ? AND key IN ('first-good-deed', 'helping-hand')",
                p[0].id());
        List<String> keys = achievements(p[0]).stream().map(a -> (String) a.get("key")).toList();
        List<String> rest = new ArrayList<>(KEYS);
        rest.removeAll(List.of("first-good-deed", "helping-hand", "big-hearted"));
        List<String> expected = new ArrayList<>(List.of("first-good-deed", "helping-hand", "big-hearted"));
        expected.addAll(rest);
        assertEquals(expected, keys);
    }

    // @spec ACH-API-002
    @Test
    void progress() {
        Member[] p = pair("Progress Me", "Progress Friend");
        for (int i = 0; i < 4; i++) {
            deed(p[0], p[1], 80, utcToday());
        }
        Map<String, Map<String, Object>> byKey = new java.util.HashMap<>();
        for (Map<String, Object> a : achievements(p[0])) {
            byKey.put((String) a.get("key"), a);
        }
        assertNull(byKey.get("helping-hand").get("progress"), "an earned achievement shows progress");
        assertEquals(Map.of("current", 320, "target", 500), byKey.get("good-egg").get("progress"));
        assertEquals(Map.of("current", 320, "target", 1000), byKey.get("legend").get("progress"));
        assertEquals(Map.of("current", 4, "target", 10), byKey.get("regular").get("progress"));
        assertEquals(Map.of("current", 1, "target", 4), byKey.get("on-a-roll").get("progress"));
        assertEquals(Map.of("current", 1, "target", 12), byKey.get("unstoppable").get("progress"));
        assertEquals(Map.of("current", 1, "target", 5), byKey.get("spreading-kindness").get("progress"));
        assertEquals(Map.of("current", 0, "target", 10), byKey.get("sweethearts").get("progress"));
        for (String none : List.of("first-good-deed", "first-thanks", "big-hearted", "top-of-the-table")) {
            assertNull(byKey.get(none).get("progress"), none);
        }
        for (Map<String, Object> a : byKey.values()) {
            if (a.get("progress") instanceof Map<?, ?> pr) {
                assertTrue(((Number) pr.get("current")).intValue() < ((Number) pr.get("target")).intValue(), a.toString());
            }
        }
    }

    // @spec ACH-API-003
    @Test
    void markingSeenByKey() {
        Member[] p = pair("Seen Me", "Seen Friend");
        deed(p[0], p[1], 100, utcToday());
        achievements(p[0]);
        Browser.Response r = post(p[0], "/api/achievements/seen", "{\"keys\":[\"big-hearted\",\"legend\",\"no-such-badge\"]}");
        assertEquals(204, r.status(), r.body());
        assertEquals(false, one(p[0], "big-hearted").get("new"));
        assertEquals(true, one(p[0], "helping-hand").get("new"), "an achievement not named was marked seen");
        assertEquals(true, one(p[0], "first-good-deed").get("new"));
        assertNull(one(p[0], "legend").get("earnedAt"), "naming an unearned achievement earned it");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM achievements WHERE user_id = ? AND key IN ('legend', 'no-such-badge')",
                Integer.class, p[0].id()));
    }

    // @spec ACH-API-004
    @Test
    void onlyThePersonSeesTheirAchievements() {
        Member[] p = pair("Private Earner", "Curious Friend");
        long g = group(p[0], "Private Badges");
        join(p[0], g, p[1]);
        deed(p[0], p[1], 100, utcToday());
        achievements(p[0]);
        assertEquals(Set.of("first-thanks"), earned(p[1]), "the friend sees someone else's achievements");
        for (String path : List.of("/api/friends", "/api/groups", "/api/groups/" + g, "/api/groups/" + g + "/leaderboard", "/api/dashboard",
                "/api/suggestions", "/api/balances")) {
            String body = p[1].http().get(path).body();
            assertFalse(body.contains("big-hearted") || body.contains("Big-hearted") || body.contains("earnedAt"), path + ": " + body);
        }
        assertEquals(404, p[1].http().get("/api/achievements/" + p[0].id()).status());
    }

    // @spec ACH-DATA-001
    @Test
    void achievementsComeInANewMigration() throws IOException {
        List<String> names;
        try (Stream<Path> s = Files.list(Path.of("src/main/resources/db/migration"))) {
            names = s.map(f -> f.getFileName().toString()).sorted().toList();
        }
        assertTrue(names.stream().anyMatch(n -> n.startsWith("V6__")), "no V6 migration: " + names);
        for (String n : names) {
            if (!n.startsWith("V6__")) {
                assertFalse(Files.readString(Path.of("src/main/resources/db/migration", n)).contains("achievements"), n + " was changed");
            }
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name = 'achievements'", Integer.class));
    }
}
