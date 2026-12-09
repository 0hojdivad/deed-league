package deedleague.friends;

import deedleague.support.AppTest;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opening and accepting invitations, and deed invitations, through the API and the served HTML.
 *
 * <p>Contract: {@code GET /api/invitations/{token}} answers
 * {@code {"inviter": user, "kind": "personal"|"deed", "deed": {"inviterDidIt", "points", "description"}}},
 * where {@code deed} is present only for deed invitations and {@code description} only when signed
 * in as someone other than the inviter. Deed invitations are made by recording a deed with an
 * invitee through the deeds API; their
 * expiry is the {@code expires_at} column of {@code invitations}.
 */
class InvitationApiTest extends AppTest {

    private static Browser.Response accept(Member m, String token) {
        return m.http().sendWithCsrf("POST", "/api/invitations/" + token + "/accept", null);
    }

    private String deedToken(Member inviter, boolean inviterDidIt, int points, String description) {
        return deedInvitation(inviter, inviterDidIt, points, description).token();
    }

    /** Whether the deed is in the member's list of deeds waiting on them. */
    private static boolean waitingOn(Member m, long deedId) {
        return Json.array(Json.object(m.http().get("/api/deeds").body()).get("waitingOnMe")).stream()
                .anyMatch(d -> Json.id(d.get("id")) == deedId);
    }

    private static String error(Browser.Response r) {
        return (String) Json.object(r.body()).get("error");
    }

    // @spec FRND-INV-001
    @Test
    void joinPathsServeThePageWhateverTheToken() {
        Member host = member("Page Host");
        String token = token(inviteLink(host));
        for (Browser b : List.of(browser(), host.http())) {
            for (String path : List.of("/join/" + token, "/join/not-a-token", "/join/" + "x".repeat(300), "/join/%3Cscript%3E")) {
                Browser.Response r = b.get(path);
                assertEquals(200, r.status(), path);
                assertTrue(r.header("Content-Type").orElse("").startsWith("text/html"), path);
                assertTrue(r.body().contains("id=\"signed-out\""), "not the web client's page: " + path);
            }
        }
    }

    // @spec FRND-INV-002, ACCT-API-002
    @Test
    void invitationIsDescribedToAnyone() {
        Member host = member("Describer");
        Browser.Response r = browser().get("/api/invitations/" + token(inviteLink(host)));
        assertEquals(200, r.status());
        Map<String, Object> inv = Json.object(r.body());
        assertEquals("personal", inv.get("kind"));
        assertEquals(host.id(), Json.id(Json.object(inv.get("inviter")).get("id")));
        assertEquals("Describer", Json.object(inv.get("inviter")).get("displayName"));
        assertFalse(inv.containsKey("deed"));

        Map<String, Object> deedInv = Json.object(browser().get("/api/invitations/" + deedToken(host, false, 30, "Fixed the bike")).body());
        assertEquals("deed", deedInv.get("kind"));
        Map<String, Object> deed = Json.object(deedInv.get("deed"));
        assertEquals(30, ((Number) deed.get("points")).intValue());
        assertEquals(false, deed.get("inviterDidIt"));
    }

    // @spec FRND-INV-003, FRND-INV-004
    @Test
    void descriptionOnlyForSignedInInvitees() {
        Member host = member("Secretive");
        String token = deedToken(host, true, 12, "Walked the dog");
        Map<String, Object> anonymous = Json.object(Json.object(browser().get("/api/invitations/" + token).body()).get("deed"));
        assertFalse(anonymous.containsKey("description"), "description shown to a visitor who is not signed in");
        assertFalse(browser().get("/join/" + token).body().contains("Walked the dog"), "description in the served HTML");

        Member guest = member("Invited Guest");
        Map<String, Object> signedIn = Json.object(Json.object(guest.http().get("/api/invitations/" + token).body()).get("deed"));
        assertEquals("Walked the dog", signedIn.get("description"));
        assertFalse(guest.http().get("/join/" + token).body().contains("Walked the dog"), "description in the served HTML");
    }

    // @spec FRND-INV-005
    @Test
    void unknownOrMalformedTokensAreGone() {
        Member m = member("Prober");
        for (String token : List.of("AAAAAAAAAAAAAAAAAAAAAA", "short", "x".repeat(500), "a.b", "abc$def")) {
            for (Browser.Response r : List.of(browser().get("/api/invitations/" + token), m.http().get("/api/invitations/" + token), accept(m, token))) {
                assertEquals(410, r.status(), token + ": " + r.body());
                assertEquals("{\"error\":\"invitation_gone\"}", r.body().replace(" ", ""));
            }
        }
    }

    // @spec FRND-INV-006
    @Test
    void acceptingMakesFriends() {
        Member host = member("Inviting Host");
        Member guest = member("Accepting Guest");
        Browser.Response r = accept(guest, token(inviteLink(host)));
        assertEquals(200, r.status());
        assertEquals(host.id(), Json.id(Json.object(r.body()).get("id")));
        assertEquals(List.of(guest.id()), friendIds(host));
    }

    // @spec FRND-INV-007
    @Test
    void ownInvitationCannotBeAccepted() {
        Member host = member("Self Inviter");
        Browser.Response r = accept(host, token(inviteLink(host)));
        assertEquals(409, r.status());
        assertEquals("own_invitation", error(r));
        Browser.Response deed = accept(host, deedToken(host, true, 5, "Own deed"));
        assertEquals(409, deed.status());
        assertEquals("own_invitation", error(deed));
        assertEquals(List.of(), friendIds(host));
    }

    // @spec FRND-INV-008
    @Test
    void friendsPersonalLinkSaysAlreadyFriends() {
        Member host = member("Old Friend");
        Member guest = member("Old Pal");
        befriend(host, guest);
        Browser.Response r = accept(guest, token(inviteLink(host)));
        assertEquals(409, r.status());
        assertEquals("already_friends", error(r));
    }

    // @spec FRND-INV-009, FRND-DINV-004
    @Test
    void deedInvitationHandsTheDeedOverForNewAndExistingFriends() {
        Member host = member("Deed Host");
        Member stranger = member("New Pal");
        InvitedDeed deed1 = deedInvitation(host, true, 20, "Painted the fence");
        assertEquals(200, accept(stranger, deed1.token()).status());
        assertTrue(waitingOn(stranger, deed1.deedId()), "the deed was not handed over");
        assertEquals(List.of(host.id()), friendIds(stranger));

        InvitedDeed deed2 = deedInvitation(host, false, 7, "Lent a ladder");
        Browser.Response again = accept(stranger, deed2.token());
        assertEquals(200, again.status(), again.body());
        assertTrue(waitingOn(stranger, deed2.deedId()), "the deed was not handed over to an existing friend");
    }

    // @spec FRND-INV-010
    @Test
    void acceptingSettlesAPendingRequest() {
        Member hub = member("Request Hub");
        Member a = member("Request Sender");
        Member b = member("Request Target");
        befriend(hub, a);
        befriend(hub, b);
        Browser.Response sent = a.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + b.id() + "}");
        assertEquals(201, sent.status(), sent.body());
        assertEquals(200, accept(a, token(inviteLink(b))).status());
        assertEquals("accepted", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class,
                Json.id(Json.object(sent.body()).get("id"))));
        assertEquals(List.of(), Json.array(Json.object(a.http().get("/api/friend-requests").body()).get("outgoing")));
    }

    // @spec FRND-INV-011
    @Test
    void removedFriendCannotUseTheRemoversLink() {
        Member remover = member("Link Remover");
        Member removed = member("Link Removed");
        befriend(remover, removed);
        remover.http().sendWithCsrf("DELETE", "/api/friends/" + removed.id(), null);
        Browser.Response r = accept(removed, token(inviteLink(remover)));
        assertEquals(410, r.status());
        assertEquals("invitation_gone", error(r));
        assertEquals(List.of(), friendIds(remover));
    }

    // @spec FRND-DINV-001
    @Test
    void deedInvitationWorksForThirtyDays() {
        Member host = member("Expiring Host");
        String token = deedToken(host, true, 3, "Watered plants");
        Boolean thirtyDays = jdbc.queryForObject("SELECT expires_at - created_at = interval '30 days' FROM invitations "
                + "WHERE kind = 'deed' AND inviter_id = ?", Boolean.class, host.id());
        assertEquals(true, thirtyDays, "a deed invitation does not expire 30 days after it was made");

        jdbc.update("UPDATE invitations SET expires_at = now() + interval '1 minute' WHERE inviter_id = ? AND kind = 'deed'", host.id());
        assertEquals(200, browser().get("/api/invitations/" + token).status(), "invitation stopped working before it expired");
        jdbc.update("UPDATE invitations SET expires_at = now() WHERE inviter_id = ? AND kind = 'deed'", host.id());
        assertEquals(410, browser().get("/api/invitations/" + token).status(), "invitation still works at its expiry");
        assertEquals(410, accept(member("Too Late"), token).status());
    }

    // @spec FRND-DINV-002
    @Test
    void deedInvitationWorksOnceEvenUnderARace() throws Exception {
        Member host = member("Race Host");
        String used = deedToken(host, true, 9, "Once only");
        assertEquals(200, accept(member("First Comer"), used).status());
        assertEquals(410, accept(member("Second Comer"), used).status());

        String raced = deedToken(host, true, 9, "Raced");
        List<Member> racers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            racers.add(member("Racer " + i));
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(racers.size());
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (Member r : racers) {
                results.add(pool.submit((Callable<Integer>) () -> {
                    start.await();
                    return accept(r, raced).status();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "statuses: " + statuses);
            assertEquals(racers.size() - 1, statuses.stream().filter(s -> s == 410).count(), "statuses: " + statuses);
        } finally {
            pool.shutdownNow();
        }
    }

    // @spec FRND-DINV-003
    @Test
    void withdrawingTheDeedCancelsItsInvitation() {
        Member host = member("Withdrawer");
        InvitedDeed deed = deedInvitation(host, true, 4, "Withdrawn deed");
        String token = deed.token();
        assertEquals(200, host.http().sendWithCsrf("POST", "/api/deeds/" + deed.deedId() + "/withdraw", null).status());
        assertEquals(410, browser().get("/api/invitations/" + token).status());
        assertEquals(410, accept(member("Too Slow"), token).status());
    }

    /** The content of the {@code <meta property="og:...">} tag, or null. */
    static String og(String html, String property) {
        Matcher m = Pattern.compile("<meta\\s+property=\"og:" + property + "\"\\s+content=\"([^\"]*)\"").matcher(html);
        return m.find() ? m.group(1) : null;
    }

    // @spec FRND-MSG-001, FRND-MSG-004
    @Test
    void personalLinkPreview() {
        Member host = member("Dave Preview");
        String html = browser().get("/join/" + token(inviteLink(host))).body();
        assertEquals("Dave Preview wants to keep score of good deeds with you", og(html, "title"));
        assertEquals("Join Dave Preview on DeedLeague, where the favours friends do for each other earn points.", og(html, "description"));
        assertEquals("http://localhost:" + port() + "/brand/logo.svg", og(html, "image"));
    }

    // @spec FRND-MSG-002, FRND-MSG-004
    @Test
    void doerDeedInvitationPreview() {
        Member host = member("Dave Doer");
        String html = browser().get("/join/" + deedToken(host, true, 30, "Drove to the airport")).body();
        assertEquals("Dave Doer did you a good deed worth 30 points", og(html, "title"));
        assertEquals("Dave Doer has logged a good deed for you on DeedLeague. Join to confirm it, or haggle over the points, "
                + "and start keeping score.", og(html, "description"));
    }

    // @spec FRND-MSG-003, FRND-MSG-004
    @Test
    void recipientDeedInvitationPreview() {
        Member host = member("Dave Thanker");
        String html = browser().get("/join/" + deedToken(host, false, 30, "Drove me to the airport")).body();
        assertEquals("Dave Thanker wants to thank you with 30 points", og(html, "title"));
        assertEquals("Dave Thanker has given you 30 points on DeedLeague for a good deed you did. Join to claim them "
                + "and start keeping score.", og(html, "description"));
    }

    // @spec FRND-MSG-005
    @Test
    void deadLinkHtmlNamesNoInviter() {
        Member host = member("Vanishing Inviter");
        String old = inviteLink(host);
        host.http().sendWithCsrf("POST", "/api/invite-link/reset", null);
        String html = browser().get("/join/" + token(old)).body();
        assertFalse(html.contains("Vanishing Inviter"), "a dead link's page names its inviter");
        assertEquals(null, og(html, "title"));
    }

    // @spec FRND-MSG-006
    @Test
    void inviterNameIsEscapedInTheHtml() {
        Browser b = browser();
        deedleague.support.FakeFacebook.Person p = newPerson("<script>alert(1)</script> & 'Q'");
        signedIn(b, p);
        b.get("/api/me");
        Member host = new Member(Json.id(Json.object(b.get("/api/me").body()).get("id")), p.name(), p, b);
        String html = browser().get("/join/" + token(inviteLink(host))).body();
        assertFalse(html.contains("<script>alert(1)</script>"), "inviter name inserted unescaped");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt; &amp; &#39;Q&#39;"), "inviter name not escaped in the preview");
    }
}
