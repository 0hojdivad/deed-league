package deedleague.deeds;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deeds with someone not yet on DeedLeague, and their deed invitations. */
class InviteeDeedTest extends DeedTest {

    private static Browser.Response accept(Member m, String token) {
        return m.http().sendWithCsrf("POST", "/api/invitations/" + token + "/accept", null);
    }

    // @spec DEED-INV-001, DEED-INV-002, FRND-DINV-005
    @Test
    void recordingWithAnInviteeGivesALink() {
        Member creator = member("Invitee Creator");
        Browser.Response r = post(creator, body("\"inviteeName\":\"  Auntie Pat \"", true, "Fixed the gate", 15, today()));
        assertEquals(201, r.status(), r.body());
        Map<String, Object> d = Json.object(r.body());
        assertNull(d.get("with"));
        assertEquals("Auntie Pat", d.get("inviteeName"));
        assertEquals("pending", d.get("status"));
        assertEquals(false, d.get("waitingOnMe"));
        String link = (String) d.get("inviteLink");
        assertNotNull(link);
        assertTrue(link.startsWith("http://localhost:" + port() + "/join/"), link);
        assertEquals(link, seen(creator, id(d)).get("inviteLink"), "the link is not shown again");

        Map<String, Object> inv = Json.object(browser().get("/api/invitations/" + token(link)).body());
        assertEquals("deed", inv.get("kind"));
        assertEquals(15, ((Number) Json.object(inv.get("deed")).get("points")).intValue());
    }

    // @spec DEED-INV-002
    @Test
    void deadLinkIsNotShown() {
        Member creator = member("Dead Link Creator");
        InvitedDeed d = deedInvitation(creator, true, 5, "Expiring");
        jdbc.update("UPDATE invitations SET expires_at = now() WHERE deed_id = ?", d.deedId());
        Map<String, Object> seen = seen(creator, d.deedId());
        assertNull(seen.get("inviteLink"), "a link that no longer works is shown");
        assertEquals("Someone New", seen.get("inviteeName"));
    }

    // @spec DEED-INV-003
    @Test
    void acceptingMakesThemTheOtherPerson() {
        Member creator = member("Handover Creator");
        Member joiner = member("Joiner");
        InvitedDeed d = deedInvitation(creator, false, 12, "Lent a drill");
        assertEquals(200, accept(joiner, d.token()).status());
        Map<String, Object> theirs = seen(joiner, d.deedId());
        assertEquals("pending", theirs.get("status"));
        assertEquals(true, theirs.get("waitingOnMe"));
        assertEquals(true, theirs.get("iDidIt"));
        assertEquals(creator.id(), Json.id(Json.object(theirs.get("with")).get("id")));
        Map<String, Object> mine = seen(creator, d.deedId());
        assertEquals(joiner.id(), Json.id(Json.object(mine.get("with")).get("id")));
        assertNull(mine.get("inviteeName"));
        assertNull(mine.get("inviteLink"));
        assertEquals(200, act(joiner, d.deedId(), "confirm").status());
    }

    // @spec DEED-INV-004
    @Test
    void withdrawingCancelsTheInvitation() {
        Member creator = member("Cancel Invite Creator");
        InvitedDeed d = deedInvitation(creator, true, 5, "Withdrawn");
        assertEquals(200, act(creator, d.deedId(), "withdraw").status());
        assertEquals(410, browser().get("/api/invitations/" + d.token()).status());
    }

    // @spec DEED-INV-005, FRND-DINV-006
    @Test
    void expiredInvitationWithdrawsTheDeedWithinAMinute() throws Exception {
        Member creator = member("Expiry Creator");
        InvitedDeed d = deedInvitation(creator, true, 5, "Never answered");
        jdbc.update("UPDATE invitations SET expires_at = now() WHERE deed_id = ?", d.deedId());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!"withdrawn".equals(status(d.deedId())) && Instant.now().isBefore(deadline)) {
            Thread.sleep(200);
        }
        assertEquals("withdrawn", status(d.deedId()));
    }

    // @spec DEED-INV-006
    @Test
    void summaryOnlyWhileWaitingOnTheInvitee() {
        Member creator = member("Summary Creator");
        InvitedDeed withdrawn = deedInvitation(creator, true, 5, "Withdrawn summary");
        act(creator, withdrawn.deedId(), "withdraw");
        jdbc.update("UPDATE invitations SET ended_at = NULL WHERE deed_id = ?", withdrawn.deedId());
        assertEquals(410, browser().get("/api/invitations/" + withdrawn.token()).status(),
                "a withdrawn deed is still offered through its invitation");
    }

    // @spec DEED-INV-007
    @Test
    void acceptingAndWithdrawingNeverInterleave() throws Exception {
        for (int round = 0; round < 6; round++) {
            Member creator = member("Interleave Creator " + round);
            Member joiner = member("Interleave Joiner " + round);
            InvitedDeed d = deedInvitation(creator, true, 5, "Raced " + round);
            List<Integer> s = AgreementTest.runTogether(List.of(
                    () -> accept(joiner, d.token()).status(),
                    () -> act(creator, d.deedId(), "withdraw").status()));
            int acceptStatus = s.get(0);
            int withdrawStatus = s.get(1);
            assertEquals(200, withdrawStatus, "withdrawing is always possible here: " + s);
            assertEquals("withdrawn", status(d.deedId()));
            if (acceptStatus == 200) {
                assertEquals(joiner.id(), jdbc.queryForObject("SELECT other_id FROM deeds WHERE id = ?", Long.class, d.deedId()),
                        "accepted, but the deed was not handed over");
                assertTrue(friendIds(joiner).contains(creator.id()));
            } else {
                assertEquals(410, acceptStatus, "statuses " + s);
                assertNull(jdbc.queryForObject("SELECT other_id FROM deeds WHERE id = ?", Long.class, d.deedId()));
            }
        }
    }
}
