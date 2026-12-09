package deedleague.deeds;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Recording deeds: POST /api/deeds. */
class RecordingTest extends DeedTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private void assertInvalid(Member creator, String json, String field) {
        long before = countDeeds(creator);
        Browser.Response r = post(creator, json);
        assertEquals(400, r.status(), json + " -> " + r.body());
        Map<String, Object> e = Json.object(r.body());
        assertEquals("invalid_deed", e.get("error"), json);
        assertEquals(field, e.get("field"), json);
        assertEquals(before, countDeeds(creator), "a deed was recorded: " + json);
    }

    private long countDeeds(Member m) {
        return jdbc.queryForObject("SELECT count(*) FROM deeds WHERE creator_id = ?", Long.class, m.id());
    }

    // @spec DEED-REC-001
    @Test
    void recordsAPendingDeedWaitingOnTheFriend() {
        Member[] p = friends("Recorder", "Recorded For");
        Browser.Response r = post(p[0], body(withFriend(p[1]), true, "Drove Sam to the airport", 30, TODAY));
        assertEquals(201, r.status(), r.body());
        Map<String, Object> d = Json.object(r.body());
        assertEquals(p[1].id(), Json.id(Json.object(d.get("with")).get("id")));
        assertEquals("pending", d.get("status"));
        assertEquals(false, d.get("waitingOnMe"));
        assertEquals(true, d.get("iCreatedIt"));
        assertEquals(0, ((Number) d.get("changes")).intValue());
        assertEquals(30, ((Number) d.get("points")).intValue());
        assertEquals(TODAY.toString(), d.get("happenedOn"));
        assertNull(d.get("inviteeName"));
        assertNull(d.get("inviteLink"));
        assertNull(d.get("removalAskedBy"));

        Map<String, Object> theirs = seen(p[1], id(d));
        assertEquals(true, theirs.get("waitingOnMe"));
        assertEquals(false, theirs.get("iCreatedIt"));
        assertEquals(p[0].id(), Json.id(Json.object(theirs.get("with")).get("id")));
    }

    // @spec DEED-REC-002
    @Test
    void creatorIsTheDoerOrTheRecipient() {
        Member[] p = friends("Doer Side", "Other Side");
        long did = id(record(p[0], p[1], true, 5, "I did this"));
        long got = id(record(p[0], p[1], false, 5, "They did this"));
        assertEquals(true, seen(p[0], did).get("iDidIt"));
        assertEquals(false, seen(p[1], did).get("iDidIt"));
        assertEquals(false, seen(p[0], got).get("iDidIt"));
        assertEquals(true, seen(p[1], got).get("iDidIt"));
    }

    // @spec DEED-REC-003
    @Test
    void descriptionIsTrimmedAndLimited() {
        Member[] p = friends("Describer", "Described");
        Map<String, Object> d = Json.object(post(p[0], body(withFriend(p[1]), true, "  Fixed the tap \t", 5, TODAY)).body());
        assertEquals("Fixed the tap", d.get("description"));
        String emoji140 = "😀".repeat(140);
        assertEquals(201, post(p[0], body(withFriend(p[1]), true, emoji140, 5, TODAY)).status(), "140 emoji refused");
        assertEquals(201, post(p[0], body(withFriend(p[1]), true, "x".repeat(140), 5, TODAY)).status());
        for (String bad : List.of("", "   ", "x".repeat(141), "😀".repeat(141), "two\nlines", "tab\there", "bell\u0007")) {
            assertInvalid(p[0], body(withFriend(p[1]), true, bad, 5, TODAY), "description");
        }
        assertInvalid(p[0], body(withFriend(p[1]), true, null, 5, TODAY), "description");
    }

    // @spec DEED-REC-004
    @Test
    void pointsAreAnIntegerFromOneToOneHundred() {
        Member[] p = friends("Pointer", "Pointed");
        assertEquals(201, post(p[0], body(withFriend(p[1]), true, "One", 1, TODAY)).status());
        assertEquals(201, post(p[0], body(withFriend(p[1]), true, "Hundred", 100, TODAY)).status());
        for (Object bad : List.of(0, 101, -5, "\"30\"", "30.0", "30.5", "null", "1e1", "true")) {
            assertInvalid(p[0], body(withFriend(p[1]), true, "Bad points", bad, TODAY), "points");
        }
    }

    // @spec DEED-REC-005
    @Test
    void dayIsARealDateWithinTheWindow() {
        Member[] p = friends("Dater", "Dated");
        for (LocalDate ok : List.of(TODAY, TODAY.minusDays(31), TODAY.plusDays(1))) {
            Browser.Response r = post(p[0], body(withFriend(p[1]), true, "On " + ok, 5, ok));
            assertEquals(201, r.status(), ok + ": " + r.body());
            assertEquals(ok.toString(), Json.object(r.body()).get("happenedOn"));
        }
        for (Object bad : List.of(TODAY.minusDays(32), TODAY.plusDays(2), "2026-02-30", "01/12/2026", "2026-1-5", "yesterday", "")) {
            assertInvalid(p[0], body(withFriend(p[1]), true, "Bad day", 5, bad), "happenedOn");
        }
        assertInvalid(p[0], body(withFriend(p[1]), true, "No day", 5, null), "happenedOn");
    }

    // @spec DEED-REC-006
    @Test
    void firstBadFieldIsNamedInOrder() {
        Member[] p = friends("Orderly", "Ordered");
        assertInvalid(p[0], body(withFriend(p[1]), true, "", 0, "nope"), "description");
        assertInvalid(p[0], body(withFriend(p[1]), true, "Fine", 0, "nope"), "points");
        assertInvalid(p[0], body(withFriend(p[1]), true, "Fine", 5, "nope"), "happenedOn");
        assertInvalid(p[0], body("\"inviteeName\":\"\"", true, "Fine", 5, TODAY), "inviteeName");
        assertInvalid(p[0], body("\"inviteeName\":\"two\\nlines\"", true, "Fine", 5, TODAY), "inviteeName");
        assertInvalid(p[0], body("\"inviteeName\":" + quote("n".repeat(61)), true, "Fine", 5, TODAY), "inviteeName");
        assertInvalid(p[0], body("\"inviteeName\":\"\"", true, "", 5, TODAY), "description");
    }

    // @spec DEED-REC-007
    @Test
    void onlyWithFriends() {
        Member a = member("Unfriended Recorder");
        Member stranger = member("Not A Friend");
        for (long target : List.of(stranger.id(), a.id(), 999_999_999L)) {
            Browser.Response r = post(a, body("\"friendId\":" + target, true, "Nope", 5, TODAY));
            assertEquals(404, r.status(), r.body());
            assertEquals("not_friends", error(r));
        }
        assertEquals(0L, countDeeds(a));
    }

    // @spec DEED-REC-008
    @Test
    void exactlyOneOfFriendOrInvitee() {
        Member[] p = friends("Both Or None", "Target");
        assertInvalid(p[0], body(withFriend(p[1]) + ",\"inviteeName\":\"Also\"", true, "Both", 5, TODAY), "with");
        assertInvalid(p[0], "{\"iDidIt\":true,\"description\":\"Neither\",\"points\":5,\"happenedOn\":\"" + TODAY + "\"}", "with");
    }

    // @spec DEED-REC-009
    @Test
    void atMostTwentyPendingPerOtherPerson() {
        Member[] p = friends("Flooder", "Flooded");
        Member other = member("Other Friend");
        befriend(p[0], other);
        for (int i = 0; i < 20; i++) {
            record(p[0], p[1], true, 1, "Deed " + i);
        }
        Browser.Response r = post(p[0], body(withFriend(p[1]), true, "One too many", 1, TODAY));
        assertEquals(429, r.status(), r.body());
        assertEquals("too_many_pending", error(r));
        assertEquals(201, post(p[0], body(withFriend(other), true, "Someone else", 1, TODAY)).status());
        // The friend's own deeds to the flooder are not limited by the flooder's.
        assertEquals(201, post(p[1], body(withFriend(p[0]), true, "Back at you", 1, TODAY)).status());

        long first = Json.id(list(p[1], "waitingOnMe").stream().filter(d -> "Deed 0".equals(d.get("description"))).findFirst().orElseThrow().get("id"));
        assertEquals(200, act(p[1], first, "confirm").status());
        assertEquals(201, post(p[0], body(withFriend(p[1]), true, "Room again", 1, TODAY)).status());

        for (int i = 0; i < 20; i++) {
            assertEquals(201, post(p[0], body("\"inviteeName\":\"Newcomer\"", true, "Invite " + i, 1, TODAY)).status());
        }
        Browser.Response invitee = post(p[0], body("\"inviteeName\":\"  Newcomer \"", true, "Too many", 1, TODAY));
        assertEquals(429, invitee.status(), invitee.body());
        assertEquals(201, post(p[0], body("\"inviteeName\":\"Another Newcomer\"", true, "Different name", 1, TODAY)).status());
    }
}
