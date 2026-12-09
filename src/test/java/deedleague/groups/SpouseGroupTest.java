package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Spouse groups: proposals, the one-per-person rule, ending, and couple's deeds. */
class SpouseGroupTest extends GroupTest {

    private String proposalStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM spouse_proposals WHERE id = ?", String.class, id);
    }

    private static long id(Browser.Response r) {
        return Json.id(Json.object(r.body()).get("id"));
    }

    private Member[] friends(String a, String b) {
        Member x = member(a);
        Member y = member(b);
        befriend(x, y);
        return new Member[] {x, y};
    }

    private Boolean coupleDeed(long deedId) {
        return jdbc.queryForObject("SELECT couple_deed FROM deeds WHERE id = ?", Boolean.class, deedId);
    }

    // @spec GRP-SPOUSE-001
    @Test
    void proposing() {
        Member[] p = friends("Proposer", "Proposed To");
        Browser.Response r = propose(p[0], p[1]);
        assertEquals(201, r.status(), r.body());
        assertEquals(p[1].id(), Json.id(Json.object(Json.object(r.body()).get("with")).get("id")));
        assertEquals("pending", proposalStatus(id(r)));
    }

    // @spec GRP-SPOUSE-002
    @Test
    void whoCannotPropose() {
        Member[] p = friends("Taken One", "Taken Two");
        spouses(p[0], p[1]);
        Member stranger = member("Proposal Stranger");
        Member single = member("Proposal Single");
        Member other = member("Proposal Other");
        befriend(single, p[0]);
        befriend(single, other);
        assertError(404, "not_friends", propose(single, stranger));
        assertError(404, "not_friends", post(single, "/api/spouse-proposals", "{\"friendId\":" + single.id() + "}"));
        assertError(409, "in_spouse_group", propose(single, p[0]));
        assertError(409, "in_spouse_group", propose(p[0], single));
        Member third = member("Proposal Third");
        befriend(single, third);
        assertEquals(201, propose(single, other).status());
        assertError(409, "proposal_pending", propose(single, third));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM spouse_proposals WHERE partner_id = ?", Integer.class, third.id()));
    }

    // @spec GRP-SPOUSE-003
    @Test
    void proposingBackAccepts() {
        Member[] p = friends("Mutual A", "Mutual B");
        Member elsewhere = member("Mutual Elsewhere");
        befriend(p[1], elsewhere);
        long theirs = id(propose(p[0], p[1]));
        long mine = id(propose(p[1], elsewhere));
        Browser.Response r = propose(p[1], p[0]);
        assertEquals(200, r.status(), r.body());
        assertEquals("spouse", Json.object(r.body()).get("type"));
        assertEquals("accepted", proposalStatus(theirs));
        assertEquals("cancelled", proposalStatus(mine));
        assertEquals(p[0].id(), Json.id(Json.object(spouse(p[1]).get("partner")).get("id")));
    }

    // @spec GRP-SPOUSE-004, GRP-SPOUSE-011
    @Test
    void acceptingCreatesTheGroup() {
        Member[] p = friends("Accepting Partner", "Accepted Partner");
        Member rival = member("Rival Suitor");
        Member rivalTarget = member("Rival Target");
        befriend(rival, p[1]);
        befriend(p[0], rivalTarget);
        long rivalProposal = id(propose(rival, p[1]));
        long proposal = id(propose(p[0], p[1]));
        Browser.Response r = answerProposal(p[1], proposal, "accept");
        assertEquals(200, r.status(), r.body());
        long g = id(r);
        assertEquals("spouse", Json.object(r.body()).get("type"));
        assertEquals("accepted", proposalStatus(proposal));
        assertEquals("cancelled", proposalStatus(rivalProposal));
        Map<String, Object> s = spouse(p[0]);
        assertEquals(g, Json.id(s.get("groupId")));
        assertEquals(p[1].id(), Json.id(Json.object(s.get("partner")).get("id")));
        assertEquals(p[0].id(), Json.id(Json.object(spouse(p[1]).get("partner")).get("id")));
        Map<String, Object> none = spouse(rival);
        assertNull(none.get("groupId"));
        assertNull(none.get("partner"));
        assertTrue(none.containsKey("groupId") && none.containsKey("partner"));
    }

    // @spec GRP-SPOUSE-005
    @Test
    void acceptingWhenAlreadyTaken() {
        Member[] p = friends("Late Accepter", "Already Paired");
        Member other = member("Quick Partner");
        long proposal = id(propose(p[0], p[1]));
        spouses(other, p[1]);
        // Pairing up cancels the proposal; put it back, as if both acceptances had raced.
        jdbc.update("UPDATE spouse_proposals SET status = 'pending', answered_at = NULL WHERE id = ?", proposal);
        assertError(409, "in_spouse_group", answerProposal(p[1], proposal, "accept"));
        assertEquals("cancelled", proposalStatus(proposal));
    }

    // @spec GRP-SPOUSE-006
    @Test
    void decliningAndCancelling() {
        Member[] p = friends("Declined Proposer", "Proposal Decliner");
        long declined = id(propose(p[0], p[1]));
        assertError(404, "no_such_proposal", answerProposal(p[0], declined, "accept"));
        assertEquals(204, answerProposal(p[1], declined, "decline").status());
        assertEquals("declined", proposalStatus(declined));
        assertError(404, "no_such_proposal", answerProposal(p[1], declined, "accept"));

        long cancelled = id(propose(p[0], p[1]));
        assertError(404, "no_such_proposal", delete(p[1], "/api/spouse-proposals/" + cancelled));
        assertEquals(204, delete(p[0], "/api/spouse-proposals/" + cancelled).status());
        assertEquals("cancelled", proposalStatus(cancelled));
        assertError(404, "no_such_proposal", delete(p[0], "/api/spouse-proposals/" + cancelled));
    }

    // @spec GRP-SPOUSE-007
    @Test
    void oneSpouseGroupEvenWhenAcceptedAtTheSameMoment() throws Exception {
        Member popular = member("Popular Partner");
        Member a = member("Suitor A");
        Member b = member("Suitor B");
        befriend(popular, a);
        befriend(popular, b);
        long pa = id(propose(a, popular));
        long pb = id(propose(b, popular));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses = new ArrayList<>();
        try {
            for (Future<Browser.Response> f : pool.invokeAll(List.<Callable<Browser.Response>>of(
                    () -> answerProposal(popular, pa, "accept"), () -> answerProposal(popular, pb, "accept")))) {
                statuses.add(f.get().status());
            }
        } finally {
            pool.shutdown();
        }
        assertTrue(statuses.contains(200), statuses.toString());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM group_members WHERE user_id = ? AND spouse", Integer.class, popular.id()));
    }

    // @spec GRP-SPOUSE-008
    @Test
    void leavingEndsItForBoth() {
        Member[] p = friends("Leaving Partner", "Left Partner");
        long g = spouses(p[0], p[1]);
        assertError(403, "not_owner", delete(p[0], "/api/groups/" + g + "/members/" + p[1].id()));
        assertEquals(204, leave(p[0], g).status());
        assertNull(spouse(p[1]).get("partner"));
        assertError(404, "no_such_group", getGroup(p[1], g));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM groups WHERE id = ?", Integer.class, g));
    }

    // @spec GRP-SPOUSE-009, FRND-SHIP-007
    @Test
    void endingTheFriendshipEndsTheSpouseGroup() {
        Member[] p = friends("Unfriending Partner", "Unfriended Partner");
        long g = spouses(p[0], p[1]);
        assertEquals(204, delete(p[0], "/api/friends/" + p[1].id()).status());
        assertNull(spouse(p[0]).get("partner"));
        assertNull(spouse(p[1]).get("partner"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM groups WHERE id = ?", Integer.class, g));
    }

    // @spec GRP-SPOUSE-010
    @Test
    void spouseGroupsHaveNoFriendsGroupFeatures() {
        Member[] p = friends("Featureless A", "Featureless B");
        Member pal = member("Featureless Pal");
        befriend(p[0], pal);
        long g = spouses(p[0], p[1]);
        assertError(409, "spouse_group", invite(p[0], g, pal));
        assertError(409, "spouse_group", groupLink(p[0], g));
        assertError(409, "spouse_group", post(p[0], "/api/groups/" + g + "/invite-link/reset", null));
        assertError(409, "spouse_group", p[0].http().get("/api/groups/" + g + "/suggestions"));
        assertError(409, "spouse_group", leaderboard(p[0], g, null));
        assertError(409, "spouse_group", p[0].http().sendWithCsrf("PATCH", "/api/groups/" + g, "{\"name\":\"Us\"}"));
        assertNull(groupOf(p[0], g).get("name"));
    }

    // @spec GRP-SPOUSE-012
    @Test
    void endingTheFriendshipCancelsProposals() {
        Member[] p = friends("Spurned Proposer", "Unfriending Target");
        long proposal = id(propose(p[0], p[1]));
        delete(p[1], "/api/friends/" + p[0].id());
        assertEquals("cancelled", proposalStatus(proposal));
    }

    // @spec GRP-SPOUSE-013
    @Test
    void acceptingWhenNoLongerFriends() {
        Member[] p = friends("Stale Proposer", "Stale Target");
        long proposal = id(propose(p[0], p[1]));
        // End the friendship behind the application's back, so the proposal is still pending.
        jdbc.update("DELETE FROM friendships WHERE least(user_a, user_b) = least(?, ?) AND greatest(user_a, user_b) = greatest(?, ?)",
                p[0].id(), p[1].id(), p[0].id(), p[1].id());
        assertError(404, "not_friends", answerProposal(p[1], proposal, "accept"));
        assertEquals("cancelled", proposalStatus(proposal));
        assertNull(spouse(p[1]).get("partner"));
    }

    // @spec GRP-COUPLE-001, DEED-FLOW-010
    @Test
    void deedsConfirmedWhileACoupleAreCouplesDeeds() {
        Member[] p = friends("Couple Deed A", "Couple Deed B");
        Member pal = member("Couple Deed Pal");
        befriend(p[0], pal);
        long before = confirmedDeed(p[0], p[1], 10);
        long g = spouses(p[0], p[1]);
        long during = confirmedDeed(p[1], p[0], 20);
        long withPal = confirmedDeed(p[0], pal, 5);
        leave(p[0], g);
        long after = confirmedDeed(p[0], p[1], 30);
        assertEquals(false, coupleDeed(before));
        assertEquals(true, coupleDeed(during));
        assertEquals(false, coupleDeed(withPal));
        assertEquals(false, coupleDeed(after));
    }

    // @spec DEED-FLOW-010
    @Test
    void pendingDeedConfirmedAfterPairingIsACouplesDeed() {
        Member[] p = friends("Pending Couple A", "Pending Couple B");
        Browser.Response r = post(p[0], "/api/deeds", "{\"friendId\":" + p[1].id() + ",\"iDidIt\":true,\"description\":\"Tea\","
                + "\"points\":1,\"happenedOn\":\"" + today() + "\"}");
        long deed = id(r);
        spouses(p[0], p[1]);
        assertEquals(200, post(p[1], "/api/deeds/" + deed + "/confirm", null).status());
        assertEquals(true, coupleDeed(deed));
    }

    // @spec GRP-COUPLE-002, DEED-FLOW-010
    @Test
    void couplesDeedsNeverCountOnFriendsGroups() {
        Member[] p = friends("Board Couple A", "Board Couple B");
        Member pal = member("Board Couple Pal");
        long club = group(p[0], "Couples Club");
        join(p[0], club, p[1]);
        join(p[0], club, pal);
        confirmedDeed(p[0], p[1], 10);
        long g = spouses(p[0], p[1]);
        confirmedDeed(p[0], p[1], 50);
        confirmedDeed(p[0], pal, 7);
        leave(p[1], g);
        Map<Long, List<Integer>> rows = board(pal, club, null);
        assertEquals(17, rows.get(p[0].id()).get(1), "points: " + rows);
        assertEquals(2, rows.get(p[0].id()).get(2), "deeds: " + rows);
        assertEquals(false, coupleDeed(confirmedDeed(p[1], p[0], 3)));
        assertEquals(3, board(pal, club, null).get(p[1].id()).get(1));
    }
}
