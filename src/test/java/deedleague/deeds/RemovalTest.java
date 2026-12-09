package deedleague.deeds;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Removing a confirmed deed by agreement. */
class RemovalTest extends DeedTest {

    private long confirmed(Member[] p, int points) {
        long d = id(record(p[0], p[1], true, points, "Confirmed deed"));
        assertEquals(200, act(p[1], d, "confirm").status());
        return d;
    }

    private static void assertChanged(Browser.Response r) {
        assertEquals(409, r.status(), r.body());
        assertEquals("deed_changed", error(r));
    }

    private static Map<String, Object> balanceWith(Member me, Member friend) {
        return Json.array(me.http().get("/api/balances").body()).stream()
                .filter(b -> Json.id(Json.object(b.get("friend")).get("id")) == friend.id()).findFirst().orElseThrow();
    }

    // @spec DEED-RM-001
    @Test
    void eitherPersonCanAsk() {
        Member[] p = friends("Asker One", "Asker Two");
        long d = confirmed(p, 10);
        Browser.Response r = act(p[1], d, "removal");
        assertEquals(200, r.status(), r.body());
        assertEquals("me", Json.object(r.body()).get("removalAskedBy"));
        assertEquals("them", seen(p[0], d).get("removalAskedBy"));
    }

    // @spec DEED-RM-002
    @Test
    void agreeingRemoves() {
        Member[] p = friends("Agree One", "Agree Two");
        long d = confirmed(p, 10);
        act(p[0], d, "removal");
        Browser.Response r = act(p[1], d, "removal/agree");
        assertEquals(200, r.status(), r.body());
        assertEquals("removed", Json.object(r.body()).get("status"));
    }

    // @spec DEED-RM-003
    @Test
    void refusingKeepsItConfirmed() {
        Member[] p = friends("Refuse One", "Refuse Two");
        long d = confirmed(p, 10);
        act(p[0], d, "removal");
        Browser.Response r = act(p[1], d, "removal/refuse");
        assertEquals(200, r.status(), r.body());
        assertEquals("confirmed", Json.object(r.body()).get("status"));
        assertNull(Json.object(r.body()).get("removalAskedBy"));
        assertEquals(200, act(p[0], d, "removal").status(), "a refused removal cannot be asked for again");
    }

    // @spec DEED-RM-004
    @Test
    void askerCanCancel() {
        Member[] p = friends("Cancel One", "Cancel Two");
        long d = confirmed(p, 10);
        act(p[0], d, "removal");
        Browser.Response r = p[0].http().sendWithCsrf("DELETE", "/api/deeds/" + d + "/removal", null);
        assertEquals(200, r.status(), r.body());
        assertNull(Json.object(r.body()).get("removalAskedBy"));
        assertEquals("confirmed", status(d));
    }

    // @spec DEED-RM-005
    @Test
    void wrongRemovalActionsAreRefused() {
        Member[] p = friends("Wrong Removal One", "Wrong Removal Two");
        long pending = id(record(p[0], p[1], true, 10, "Still pending"));
        assertChanged(act(p[0], pending, "removal"));

        long d = confirmed(p, 10);
        assertChanged(act(p[1], d, "removal/agree"));
        assertChanged(p[0].http().sendWithCsrf("DELETE", "/api/deeds/" + d + "/removal", null));
        act(p[0], d, "removal");
        assertChanged(act(p[0], d, "removal"));
        assertChanged(act(p[1], d, "removal"));
        assertChanged(act(p[0], d, "removal/agree"));
        assertChanged(act(p[0], d, "removal/refuse"));
        assertChanged(p[1].http().sendWithCsrf("DELETE", "/api/deeds/" + d + "/removal", null));
        assertEquals("confirmed", status(d));

        long other = confirmed(p, 5);
        p[0].http().sendWithCsrf("DELETE", "/api/friends/" + p[1].id(), null);
        assertChanged(act(p[0], other, "removal"));
    }

    // @spec DEED-RM-006, DEED-BAL-001
    @Test
    void stillCountsWhileAsked() {
        Member[] p = friends("Counted One", "Counted Two");
        long d = confirmed(p, 25);
        act(p[1], d, "removal");
        assertEquals(25, ((Number) balanceWith(p[0], p[1]).get("mine")).intValue());
        act(p[0], d, "removal/agree");
        assertEquals(0, ((Number) balanceWith(p[0], p[1]).get("mine")).intValue());
    }
}
