package deedleague.deeds;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Confirming, declining, haggling over and withdrawing deeds. */
class AgreementTest extends DeedTest {

    private static void assertChanged(Browser.Response r) {
        assertEquals(409, r.status(), r.body());
        assertEquals("deed_changed", error(r));
    }

    // @spec DEED-FLOW-001
    @Test
    void confirming() {
        Member[] p = friends("Confirm Creator", "Confirmer");
        long d = id(record(p[0], p[1], true, 20, "Cooked dinner"));
        Browser.Response r = act(p[1], d, "confirm");
        assertEquals(200, r.status(), r.body());
        assertEquals("confirmed", Json.object(r.body()).get("status"));
        assertEquals("confirmed", status(d));
    }

    // @spec DEED-FLOW-002
    @Test
    void declining() {
        Member[] p = friends("Decline Creator", "Decliner");
        long d = id(record(p[0], p[1], true, 20, "Claimed too much"));
        Browser.Response r = act(p[1], d, "decline");
        assertEquals(200, r.status(), r.body());
        assertEquals("declined", Json.object(r.body()).get("status"));
    }

    // @spec DEED-FLOW-003
    @Test
    void changingPointsSendsItBack() {
        Member[] p = friends("Haggle Creator", "Haggler");
        long d = id(record(p[0], p[1], true, 50, "Helped move house"));
        Browser.Response r = changePoints(p[1], d, 30);
        assertEquals(200, r.status(), r.body());
        Map<String, Object> after = Json.object(r.body());
        assertEquals(30, ((Number) after.get("points")).intValue());
        assertEquals(1, ((Number) after.get("changes")).intValue());
        assertEquals(false, after.get("waitingOnMe"));
        assertEquals(true, seen(p[0], d).get("waitingOnMe"));

        assertEquals(200, changePoints(p[0], d, 40).status());
        assertEquals(200, changePoints(p[1], d, 35).status());
        Map<String, Object> third = seen(p[0], d);
        assertEquals(3, ((Number) third.get("changes")).intValue());
        assertEquals(true, third.get("waitingOnMe"));
        assertEquals(200, act(p[0], d, "confirm").status());
        assertEquals(35, ((Number) seen(p[1], d).get("points")).intValue());
    }

    // @spec DEED-FLOW-004
    @Test
    void noFourthChangeAndNoSameValue() {
        Member[] p = friends("Limit Creator", "Limit Haggler");
        long d = id(record(p[0], p[1], true, 50, "Haggled"));
        assertChanged(changePoints(p[1], d, 50));
        changePoints(p[1], d, 40);
        changePoints(p[0], d, 45);
        changePoints(p[1], d, 42);
        assertChanged(changePoints(p[0], d, 44));
        assertEquals(42, ((Number) seen(p[0], d).get("points")).intValue());
        assertEquals(200, act(p[0], d, "decline").status());
    }

    // @spec DEED-REC-004, DEED-FLOW-003
    @Test
    void changedPointsAreValidatedToo() {
        Member[] p = friends("Validated Creator", "Validated Haggler");
        long d = id(record(p[0], p[1], true, 50, "Validated"));
        for (Object bad : List.of(0, 101, "\"40\"", "40.0", "null")) {
            Browser.Response r = changePoints(p[1], d, bad);
            assertEquals(400, r.status(), bad + ": " + r.body());
            assertEquals("points", Json.object(r.body()).get("field"));
        }
        assertEquals(0, ((Number) seen(p[1], d).get("changes")).intValue());
    }

    // @spec DEED-FLOW-005
    @Test
    void creatorWithdrawsWhileItWaitsOnTheOther() {
        Member[] p = friends("Withdrawer", "Withdrawn From");
        long d = id(record(p[0], p[1], true, 10, "Second thoughts"));
        Browser.Response r = act(p[0], d, "withdraw");
        assertEquals(200, r.status(), r.body());
        assertEquals("withdrawn", Json.object(r.body()).get("status"));

        long back = id(record(p[0], p[1], true, 10, "Haggled back"));
        changePoints(p[1], back, 5);
        assertChanged(act(p[0], back, "withdraw"));
    }

    // @spec DEED-FLOW-006
    @Test
    void onlyThePersonWaitedOnActs() {
        Member[] p = friends("Wrong Turn Creator", "Wrong Turn Other");
        long d = id(record(p[0], p[1], true, 10, "Whose move"));
        assertChanged(act(p[0], d, "confirm"));
        assertChanged(act(p[0], d, "decline"));
        assertChanged(changePoints(p[0], d, 12));
        assertChanged(act(p[1], d, "withdraw"));
        assertEquals("pending", status(d));
    }

    // @spec DEED-FLOW-007
    @Test
    void simultaneousActionsApplyOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            Member[] p = friends("Race Creator " + round, "Race Other " + round);
            long d = id(record(p[0], p[1], true, 10, "Raced"));
            List<Callable<Integer>> actions = List.of(
                    () -> act(p[1], d, "confirm").status(),
                    () -> act(p[1], d, "decline").status(),
                    () -> changePoints(p[1], d, 11).status(),
                    () -> act(p[0], d, "withdraw").status());
            List<Integer> statuses = runTogether(actions);
            assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "round " + round + ": " + statuses);
            assertTrue(statuses.stream().allMatch(s -> s == 200 || s == 409), "round " + round + ": " + statuses);
        }
    }

    // @spec DEED-FLOW-007
    @Test
    void simultaneousRemovalActionsApplyOnce() throws Exception {
        Member[] p = friends("Removal Racer", "Removal Racer Two");
        long d = id(record(p[0], p[1], true, 10, "Removal race"));
        act(p[1], d, "confirm");
        assertEquals(200, act(p[0], d, "removal").status());
        List<Integer> statuses = runTogether(List.of(
                () -> act(p[1], d, "removal/agree").status(),
                () -> act(p[1], d, "removal/refuse").status(),
                () -> p[0].http().sendWithCsrf("DELETE", "/api/deeds/" + d + "/removal", null).status()));
        assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "statuses " + statuses);
    }

    static List<Integer> runTogether(List<Callable<Integer>> actions) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(actions.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> a : actions) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return a.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    // @spec DEED-FLOW-008
    @Test
    void someoneElsesDeedIsNotFound() {
        Member[] p = friends("Owner One", "Owner Two");
        Member outsider = member("Snooper");
        long d = id(record(p[0], p[1], true, 10, "Private"));
        for (Browser.Response r : List.of(act(outsider, d, "confirm"), changePoints(outsider, d, 5), act(outsider, d, "removal"),
                act(p[1], 999_999_999L, "confirm"))) {
            assertEquals(404, r.status(), r.body());
            assertEquals("{\"error\":\"no_such_deed\"}", r.body().replace(" ", ""));
        }
        assertEquals("pending", status(d));
    }

    // @spec DEED-FLOW-009
    @Test
    void finishedDeedsNeverChange() {
        Member[] p = friends("Final Creator", "Final Other");
        long declined = id(record(p[0], p[1], true, 10, "Declined one"));
        act(p[1], declined, "decline");
        long withdrawn = id(record(p[0], p[1], true, 10, "Withdrawn one"));
        act(p[0], withdrawn, "withdraw");
        long removed = id(record(p[0], p[1], true, 10, "Removed one"));
        act(p[1], removed, "confirm");
        act(p[0], removed, "removal");
        act(p[1], removed, "removal/agree");
        for (long d : List.of(declined, withdrawn, removed)) {
            String before = status(d);
            for (Member m : p) {
                for (String action : List.of("confirm", "decline", "withdraw", "removal")) {
                    assertChanged(act(m, d, action));
                }
                assertChanged(changePoints(m, d, 3));
            }
            assertEquals(before, status(d));
        }
    }
}
