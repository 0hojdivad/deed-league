package deedleague.deeds;

import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What happens to deeds when a friendship ends, and the balances that go with them. */
class FriendshipEndTest extends DeedTest {

    private static List<Long> balanceFriends(Member m) {
        return Json.array(m.http().get("/api/balances").body()).stream().map(b -> Json.id(Json.object(b.get("friend")).get("id"))).toList();
    }

    // @spec DEED-FRND-001, FRND-SHIP-006
    @Test
    void pendingDeedsAreWithdrawn() {
        Member[] p = friends("Parting One", "Parting Two");
        long waitingOnTwo = id(record(p[0], p[1], true, 10, "Pending one way"));
        long waitingOnOne = id(record(p[1], p[0], true, 10, "Pending the other way"));
        long haggled = id(record(p[0], p[1], true, 10, "Haggled"));
        changePoints(p[1], haggled, 8);
        p[1].http().sendWithCsrf("DELETE", "/api/friends/" + p[0].id(), null);
        for (long d : List.of(waitingOnTwo, waitingOnOne, haggled)) {
            assertEquals("withdrawn", status(d));
        }
    }

    // @spec DEED-FRND-002
    @Test
    void confirmedDeedsStayAndRequestsClose() {
        Member[] p = friends("Kept One", "Kept Two");
        long d = id(record(p[0], p[1], true, 10, "Confirmed before parting"));
        act(p[1], d, "confirm");
        act(p[1], d, "removal");
        p[0].http().sendWithCsrf("DELETE", "/api/friends/" + p[1].id(), null);
        assertEquals("confirmed", status(d));
        Map<String, Object> seen = seen(p[0], d);
        assertNull(seen.get("removalAskedBy"));
    }

    // @spec DEED-FRND-003, DEED-BAL-001
    @Test
    void balanceHiddenUntilFriendsAgain() {
        Member[] p = friends("Balance One", "Balance Two");
        long d = id(record(p[0], p[1], true, 15, "Before"));
        act(p[1], d, "confirm");
        long back = id(record(p[1], p[0], true, 4, "Back"));
        act(p[0], back, "confirm");
        assertTrue(balanceFriends(p[0]).contains(p[1].id()));
        Map<String, Object> b = Json.array(p[0].http().get("/api/balances").body()).stream()
                .filter(x -> Json.id(Json.object(x.get("friend")).get("id")) == p[1].id()).findFirst().orElseThrow();
        assertEquals(15, ((Number) b.get("mine")).intValue());
        assertEquals(4, ((Number) b.get("theirs")).intValue());

        p[0].http().sendWithCsrf("DELETE", "/api/friends/" + p[1].id(), null);
        assertFalse(balanceFriends(p[0]).contains(p[1].id()));
        assertFalse(balanceFriends(p[1]).contains(p[0].id()));

        // The remover accepts the removed person's link (the removed person cannot use the remover's).
        befriend(p[1], p[0]);
        Map<String, Object> again = Json.array(p[1].http().get("/api/balances").body()).stream()
                .filter(x -> Json.id(Json.object(x.get("friend")).get("id")) == p[0].id()).findFirst().orElseThrow();
        assertEquals(4, ((Number) again.get("mine")).intValue());
        assertEquals(15, ((Number) again.get("theirs")).intValue());
    }

    // @spec DEED-BAL-001
    @Test
    void everyFriendHasABalanceAndOnlyConfirmedDeedsCount() {
        Member[] p = friends("All Square One", "All Square Two");
        Member other = member("Third Friend");
        befriend(p[0], other);
        id(record(p[0], p[1], true, 50, "Still pending"));
        long declined = id(record(p[0], p[1], true, 40, "Declined"));
        act(p[1], declined, "decline");
        List<Map<String, Object>> balances = Json.array(p[0].http().get("/api/balances").body());
        assertEquals(2, balances.size());
        for (Map<String, Object> b : balances) {
            assertEquals(0, ((Number) b.get("mine")).intValue());
            assertEquals(0, ((Number) b.get("theirs")).intValue());
            assertTrue(Json.object(b.get("friend")).containsKey("displayName"));
        }
    }
}
