package deedleague.friends;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Friend requests.
 *
 * <p>Contract: a request appears as {@code {"id", "user", "sentAt"}}, where {@code user} is the
 * other person. Two people become suggestions to each other by sharing a friend.
 */
class FriendRequestTest extends AppTest {

    /** Two people who share a friend, so each is suggested to the other. */
    private Member[] pair(String a, String b) {
        Member hub = member("Hub of " + a);
        Member x = member(a);
        Member y = member(b);
        befriend(hub, x);
        befriend(hub, y);
        return new Member[] {x, y};
    }

    private static Browser.Response send(Member from, Member to) {
        return from.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + to.id() + "}");
    }

    private static Map<String, Object> requests(Member m) {
        Browser.Response r = m.http().get("/api/friend-requests");
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    private static long requestId(Browser.Response sent) {
        return Json.id(Json.object(sent.body()).get("id"));
    }

    private long pendingBetween(Member a, Member b) {
        return jdbc.queryForObject("SELECT count(*) FROM friend_requests WHERE status = 'pending' AND "
                + "((sender_id = ? AND recipient_id = ?) OR (sender_id = ? AND recipient_id = ?))", Long.class,
                a.id(), b.id(), b.id(), a.id());
    }

    // @spec FRND-REQ-001, FRND-REQ-005
    @Test
    void sendingToASuggestionCreatesAPendingRequest() {
        Member[] p = pair("Asker", "Asked");
        Browser.Response r = send(p[0], p[1]);
        assertEquals(201, r.status(), r.body());
        Map<String, Object> req = Json.object(r.body());
        assertEquals(p[1].id(), Json.id(Json.object(req.get("user")).get("id")));

        List<Map<String, Object>> outgoing = Json.array(requests(p[0]).get("outgoing"));
        assertEquals(1, outgoing.size());
        assertEquals(Set.of("id", "user", "sentAt"), outgoing.get(0).keySet());
        List<Map<String, Object>> incoming = Json.array(requests(p[1]).get("incoming"));
        assertEquals(1, incoming.size());
        assertEquals(p[0].id(), Json.id(Json.object(incoming.get(0).get("user")).get("id")));
        assertEquals("Asker", Json.object(incoming.get(0).get("user")).get("displayName"));
    }

    // @spec FRND-REQ-002
    @Test
    void sendingToSomeoneNotSuggestedIs404() {
        Member a = member("Pesterer");
        Member stranger = member("Unconnected");
        for (long target : List.of(stranger.id(), a.id(), 999_999_999L)) {
            Browser.Response r = a.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + target + "}");
            assertEquals(404, r.status(), r.body());
            assertEquals("not_suggested", Json.object(r.body()).get("error"));
        }
        Member[] p = pair("Already", "Friends");
        befriend(p[0], p[1]);
        assertEquals(404, send(p[0], p[1]).status(), "request to an existing friend");
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM friend_requests WHERE sender_id = ?", Long.class, a.id()));
    }

    // @spec FRND-REQ-003
    @Test
    void crossingRequestAcceptsTheFirst() {
        Member[] p = pair("First Asker", "Second Asker");
        assertEquals(201, send(p[0], p[1]).status());
        Browser.Response crossing = send(p[1], p[0]);
        assertEquals(200, crossing.status(), crossing.body());
        assertEquals(p[0].id(), Json.id(Json.object(crossing.body()).get("id")));
        assertEquals(List.of(p[1].id()), friendIds(p[0]).stream().filter(id -> id == p[1].id()).toList());
        assertEquals(0L, pendingBetween(p[0], p[1]));
    }

    // @spec FRND-REQ-003, FRND-REQ-004
    @Test
    void simultaneousRequestsEndAsFriends() throws Exception {
        for (int round = 0; round < 5; round++) {
            Member[] p = pair("Racer A" + round, "Racer B" + round);
            CountDownLatch go = new CountDownLatch(1);
            CompletableFuture<Integer> ab = CompletableFuture.supplyAsync(() -> {
                await(go);
                return send(p[0], p[1]).status();
            });
            CompletableFuture<Integer> ba = CompletableFuture.supplyAsync(() -> {
                await(go);
                return send(p[1], p[0]).status();
            });
            go.countDown();
            int s1 = ab.get();
            int s2 = ba.get();
            assertTrue((s1 == 201 || s1 == 200) && (s2 == 201 || s2 == 200), "statuses " + s1 + ", " + s2);
            assertTrue(friendIds(p[0]).contains(p[1].id()), "simultaneous requests did not end as friends (round " + round + ")");
            assertEquals(0L, pendingBetween(p[0], p[1]), "pending request left (round " + round + ")");
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    // @spec FRND-REQ-004
    @Test
    void repeatedSendKeepsOnePendingRequest() {
        Member[] p = pair("Repeater", "Repeated");
        assertEquals(201, send(p[0], p[1]).status());
        Browser.Response again = send(p[0], p[1]);
        assertEquals(404, again.status(), "a second request while one is pending: " + again.body());
        assertEquals(1L, pendingBetween(p[0], p[1]));
    }

    // @spec FRND-REQ-006
    @Test
    void acceptingMakesFriends() {
        Member[] p = pair("Accept Sender", "Accept Recipient");
        long id = requestId(send(p[0], p[1]));
        Browser.Response r = p[1].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/accept", null);
        assertEquals(200, r.status(), r.body());
        assertEquals(p[0].id(), Json.id(Json.object(r.body()).get("id")));
        assertTrue(friendIds(p[0]).contains(p[1].id()));
        assertEquals("accepted", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class, id));
    }

    // @spec FRND-REQ-007, FRND-REQ-010
    @Test
    void decliningIsSilentToTheSender() {
        Member[] p = pair("Declined Sender", "Decliner");
        long id = requestId(send(p[0], p[1]));
        assertEquals(204, p[1].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/decline", null).status());
        assertEquals("declined", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class, id));
        assertEquals(List.of(), Json.array(requests(p[0]).get("outgoing")), "declined request still shown to the sender");
        assertFalse(requests(p[0]).toString().contains("declined"), "the sender is told of the decline");
        assertFalse(friendIds(p[0]).contains(p[1].id()));
    }

    // @spec FRND-REQ-008
    @Test
    void senderCanCancel() {
        Member[] p = pair("Canceller", "Cancelled For");
        long id = requestId(send(p[0], p[1]));
        assertEquals(204, p[0].http().sendWithCsrf("DELETE", "/api/friend-requests/" + id, null).status());
        assertEquals("cancelled", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class, id));
        assertEquals(List.of(), Json.array(requests(p[1]).get("incoming")));
    }

    // @spec FRND-REQ-009
    @Test
    void onlyThePeopleInAPendingRequestCanActOnIt() {
        Member[] p = pair("Owner Sender", "Owner Recipient");
        Member outsider = member("Meddler");
        long id = requestId(send(p[0], p[1]));
        List<Browser.Response> wrong = List.of(
                p[0].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/accept", null),
                p[0].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/decline", null),
                p[1].http().sendWithCsrf("DELETE", "/api/friend-requests/" + id, null),
                outsider.http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/accept", null),
                outsider.http().sendWithCsrf("DELETE", "/api/friend-requests/" + id, null),
                p[1].http().sendWithCsrf("POST", "/api/friend-requests/999999999/accept", null));
        for (Browser.Response r : wrong) {
            assertEquals(404, r.status(), r.body());
            assertEquals("no_such_request", Json.object(r.body()).get("error"));
        }
        assertEquals("pending", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class, id));

        assertEquals(204, p[1].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/decline", null).status());
        Browser.Response late = p[1].http().sendWithCsrf("POST", "/api/friend-requests/" + id + "/accept", null);
        assertEquals(404, late.status(), "answering a request that is no longer pending");
        assertEquals("declined", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class, id));
    }
}
