package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Creating, viewing, renaming and leaving friends groups, and the limits on them. */
class GroupsApiTest extends GroupTest {

    // @spec GRP-MAKE-001
    @Test
    void creatingAGroup() {
        Member owner = member("Group Founder");
        Browser.Response r = create(owner, "Book Club");
        assertEquals(201, r.status(), r.body());
        Map<String, Object> g = Json.object(r.body());
        assertEquals("friends", g.get("type"));
        assertEquals("Book Club", g.get("name"));
        assertEquals(owner.id(), Json.id(Json.object(g.get("owner")).get("id")));
        assertEquals(true, g.get("iAmOwner"));
        assertEquals(List.of(owner.id()), memberIds(owner, Json.id(g.get("id"))));
    }

    // @spec GRP-MAKE-002
    @Test
    void namesAreTrimmedAndChecked() {
        Member owner = member("Name Checker");
        assertEquals("Padded", Json.object(create(owner, "  Padded \t").body()).get("name"));
        assertEquals(201, create(owner, "x".repeat(40)).status());
        assertEquals(201, create(owner, "😀".repeat(40)).status(), "40 code points must be accepted");
        int before = ((List<?>) groups(owner).get("groups")).size();
        for (String bad : new String[] {"", "   ", "x".repeat(41), "Two\nlines", "Tab\tinside", "Bell\u0007"}) {
            assertError(400, "invalid_group", create(owner, bad));
        }
        assertError(400, "invalid_group", create(owner, null));
        assertEquals(before, ((List<?>) groups(owner).get("groups")).size(), "a bad name created a group");
    }

    // @spec GRP-MAKE-003
    @Test
    void atMostTwentyFriendsGroups() {
        Member busy = member("Busy Joiner");
        for (int i = 0; i < 20; i++) {
            group(busy, "Busy " + i);
        }
        assertError(409, "too_many_groups", create(busy, "One Too Many"));

        Member host = member("Busy Host");
        long g = group(host, "Wanted");
        befriend(host, busy);
        Browser.Response inv = invite(host, g, busy);
        assertError(409, "too_many_groups", answer(busy, invitationId(inv), "accept"));
        assertError(409, "too_many_groups", acceptToken(busy, groupLinkToken(host, g)));
        assertFalse(memberIds(host, g).contains(busy.id()));
    }

    // @spec GRP-MAKE-003
    @Test
    void twentyGroupLimitHoldsForJoinsAtTheSameMoment() throws Exception {
        Member busy = member("Racing Joiner");
        for (int i = 0; i < 19; i++) {
            group(busy, "Race " + i);
        }
        Member h1 = member("Race Host One");
        Member h2 = member("Race Host Two");
        String t1 = groupLinkToken(h1, group(h1, "Race A"));
        String t2 = groupLinkToken(h2, group(h2, "Race B"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Browser.Response>> jobs = List.of(() -> acceptToken(busy, t1), () -> acceptToken(busy, t2));
            List<Integer> statuses = new ArrayList<>();
            for (Future<Browser.Response> f : pool.invokeAll(jobs)) {
                statuses.add(f.get().status());
            }
            assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "statuses: " + statuses);
        } finally {
            pool.shutdown();
        }
        assertEquals(20, ((List<?>) groups(busy).get("groups")).size());
    }

    // @spec GRP-MAKE-004
    @Test
    void ownerRenames() {
        Member owner = member("Renamer");
        long g = group(owner, "Old Name");
        Browser.Response r = owner.http().sendWithCsrf("PATCH", "/api/groups/" + g, "{\"name\":\" New Name \"}");
        assertEquals(200, r.status(), r.body());
        assertEquals("New Name", Json.object(r.body()).get("name"));
        assertEquals("New Name", groupOf(owner, g).get("name"));
        assertError(400, "invalid_group", owner.http().sendWithCsrf("PATCH", "/api/groups/" + g, "{\"name\":\"\"}"));
    }

    // @spec GRP-MAKE-005
    @Test
    void onlyTheOwnerRunsTheGroup() {
        Member owner = member("Boss");
        Member other = member("Not Boss");
        Member third = member("Third Wheel");
        long g = group(owner, "Bossed");
        join(owner, g, other);
        join(owner, g, third);
        assertError(403, "not_owner", other.http().sendWithCsrf("PATCH", "/api/groups/" + g, "{\"name\":\"Mine\"}"));
        assertError(403, "not_owner", removeMember(other, g, third));
        assertError(403, "not_owner", groupLink(other, g));
        assertError(403, "not_owner", post(other, "/api/groups/" + g + "/invite-link/reset", null));
        assertEquals("Bossed", groupOf(owner, g).get("name"));
        assertTrue(memberIds(owner, g).contains(third.id()));
    }

    // @spec GRP-MAKE-006
    @Test
    void groupsOfOthersAreNotFound() {
        Member owner = member("Private Owner");
        Member outsider = member("Outsider");
        long g = group(owner, "Private");
        for (Browser.Response r : List.of(getGroup(outsider, g), getGroup(outsider, 999_999_999L),
                leaderboard(outsider, g, null), outsider.http().get("/api/groups/" + g + "/suggestions"),
                outsider.http().sendWithCsrf("PATCH", "/api/groups/" + g, "{\"name\":\"Hijack\"}"),
                invite(outsider, g, owner), leave(outsider, g))) {
            assertError(404, "no_such_group", r);
        }
        assertError(404, "no_such_group", getGroup(outsider, 999_999_999L));
    }

    // @spec GRP-MAKE-007
    @Test
    void listingGroupsInvitationsAndProposals() {
        Member me = member("Lister");
        Member partner = member("Lister Partner");
        Member host = member("Lister Host");
        Member asker = member("Lister Asker");
        long b = group(me, "banana club");
        long a = group(me, "Apple Club");
        long spouse = spouses(me, partner);
        long hosted = group(host, "Hosted");
        befriend(host, me);
        long inv = invitationId(invite(host, hosted, me));
        befriend(asker, partner);

        Map<String, Object> all = groups(me);
        List<Map<String, Object>> gs = Json.array(all.get("groups"));
        assertEquals(List.of(spouse, a, b), gs.stream().map(g -> Json.id(g.get("id"))).toList());
        assertEquals(Set.of("id", "type", "name", "owner", "memberCount", "partner"), gs.get(1).keySet());
        assertEquals("spouse", gs.get(0).get("type"));
        assertNull(gs.get(0).get("name"));
        assertNull(gs.get(0).get("owner"));
        assertEquals(partner.id(), Json.id(Json.object(gs.get(0).get("partner")).get("id")));
        assertEquals(2, ((Number) gs.get(0).get("memberCount")).intValue());
        assertEquals("friends", gs.get(1).get("type"));
        assertEquals(me.id(), Json.id(Json.object(gs.get(1).get("owner")).get("id")));
        assertEquals(1, ((Number) gs.get(1).get("memberCount")).intValue());
        assertNull(gs.get(1).get("partner"));

        List<Map<String, Object>> invitations = Json.array(all.get("invitations"));
        assertEquals(1, invitations.size());
        assertEquals(inv, Json.id(invitations.get(0).get("id")));
        assertEquals(hosted, Json.id(Json.object(invitations.get(0).get("group")).get("id")));
        assertEquals("Hosted", Json.object(invitations.get(0).get("group")).get("name"));
        assertEquals(host.id(), Json.id(Json.object(invitations.get(0).get("from")).get("id")));

        Member single = member("Lister Single");
        Member suitor = member("Lister Suitor");
        Member crush = member("Lister Crush");
        befriend(single, suitor);
        befriend(single, crush);
        long in = Json.id(Json.object(propose(suitor, single).body()).get("id"));
        long out = Json.id(Json.object(propose(single, crush).body()).get("id"));
        Map<String, Object> proposals = Json.object(groups(single).get("proposals"));
        List<Map<String, Object>> incoming = Json.array(proposals.get("incoming"));
        List<Map<String, Object>> outgoing = Json.array(proposals.get("outgoing"));
        assertEquals(in, Json.id(incoming.get(0).get("id")));
        assertEquals(suitor.id(), Json.id(Json.object(incoming.get(0).get("with")).get("id")));
        assertEquals(out, Json.id(outgoing.get(0).get("id")));
        assertEquals(crush.id(), Json.id(Json.object(outgoing.get(0).get("with")).get("id")));
    }

    // @spec GRP-MAKE-008
    @Test
    void viewingAGroup() {
        Member owner = member("viewer owner");
        Member zed = member("Zed Viewer");
        Member amy = member("Amy Viewer");
        long g = group(owner, "Viewed");
        join(owner, g, zed);
        join(owner, g, amy);
        Map<String, Object> asOwner = groupOf(owner, g);
        assertEquals(Set.of("id", "type", "name", "owner", "members", "iAmOwner"), asOwner.keySet());
        assertEquals(true, asOwner.get("iAmOwner"));
        assertEquals(List.of(amy.id(), owner.id(), zed.id()), memberIds(owner, g), "members are not in name order, ignoring case");
        Map<String, Object> first = Json.array(asOwner.get("members")).get(0);
        assertTrue(first.containsKey("joinedAt") && first.containsKey("displayName") && first.containsKey("pictureUrl"), first.toString());
        assertEquals(false, groupOf(zed, g).get("iAmOwner"));

        Member p1 = member("Viewed Partner One");
        Member p2 = member("Viewed Partner Two");
        long s = spouses(p1, p2);
        Map<String, Object> sp = groupOf(p1, s);
        assertEquals("spouse", sp.get("type"));
        assertNull(sp.get("name"));
        assertNull(sp.get("owner"));
        assertEquals(false, sp.get("iAmOwner"));
    }

    // @spec GRP-MAKE-009
    @Test
    void atMostFiftyMembers() {
        Member owner = member("Full Owner");
        Member late = member("Too Late");
        long g = group(owner, "Packed");
        fillWithStrangers(g, 49);
        assertError(409, "group_full", acceptToken(late, groupLinkToken(owner, g)));
        befriend(owner, late);
        long inv = invitationId(invite(owner, g, late));
        assertError(409, "group_full", answer(late, inv, "accept"));
        assertEquals(50, memberIds(owner, g).size());
    }

    // @spec GRP-MAKE-009
    @Test
    void fiftyMemberLimitHoldsForJoinsAtTheSameMoment() throws Exception {
        Member owner = member("Race Full Owner");
        long g = group(owner, "Nearly Packed");
        fillWithStrangers(g, 48);
        String t = groupLinkToken(owner, g);
        Member x = member("Racer X");
        Member y = member("Racer Y");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses = new ArrayList<>();
        try {
            for (Future<Browser.Response> f : pool.invokeAll(List.<Callable<Browser.Response>>of(() -> acceptToken(x, t), () -> acceptToken(y, t)))) {
                statuses.add(f.get().status());
            }
        } finally {
            pool.shutdown();
        }
        assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
        assertEquals(50, memberIds(owner, g).size());
    }

    // @spec GRP-MAKE-010
    @Test
    void tooManyGroupsBeatsGroupFull() {
        Member busy = member("Doubly Refused");
        for (int i = 0; i < 20; i++) {
            group(busy, "Mine " + i);
        }
        Member owner = member("Full And Busy Owner");
        long g = group(owner, "Full Too");
        fillWithStrangers(g, 49);
        assertError(409, "too_many_groups", acceptToken(busy, groupLinkToken(owner, g)));
    }

    // @spec GRP-MEM-001
    @Test
    void leaving() {
        Member owner = member("Stayer");
        Member leaver = member("Leaver");
        long g = group(owner, "Leaky");
        join(owner, g, leaver);
        Browser.Response r = leave(leaver, g);
        assertEquals(204, r.status(), r.body());
        assertEquals(List.of(owner.id()), memberIds(owner, g));
        assertError(404, "no_such_group", getGroup(leaver, g));
    }

    // @spec GRP-MEM-002
    @Test
    void ownerRemovesAMember() {
        Member owner = member("Remover Owner");
        Member gone = member("Removed Member");
        long g = group(owner, "Strict");
        join(owner, g, gone);
        assertEquals(204, removeMember(owner, g, gone).status());
        assertEquals(List.of(owner.id()), memberIds(owner, g));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM group_removals WHERE group_id = ? AND user_id = ?", Integer.class, g, gone.id()));
    }

    // @spec GRP-MEM-003
    @Test
    void removingSomeoneNotInTheGroup() {
        Member owner = member("Remover Of Nobody");
        Member stranger = member("Never Joined");
        long g = group(owner, "Small");
        assertError(404, "no_such_member", removeMember(owner, g, stranger));
        assertError(404, "no_such_member", delete(owner, "/api/groups/" + g + "/members/999999999"));
    }

    // @spec GRP-MEM-004
    @Test
    void earliestMemberTakesOverWhenTheOwnerLeaves() {
        Member owner = member("Departing Owner");
        Member first = member("Zz First Joiner");
        Member second = member("Aa Second Joiner");
        long g = group(owner, "Succession");
        join(owner, g, first);
        join(owner, g, second);
        assertEquals(204, leave(owner, g).status());
        Map<String, Object> after = groupOf(second, g);
        assertEquals(first.id(), Json.id(Json.object(after.get("owner")).get("id")));
        assertEquals(true, groupOf(first, g).get("iAmOwner"));
    }

    // @spec GRP-MEM-004
    @Test
    void lowestIdWinsAmongMembersWhoJoinedTogether() {
        Member owner = member("Tied Owner");
        Member a = member("Tied A");
        Member b = member("Tied B");
        long g = group(owner, "Tied");
        join(owner, g, a);
        join(owner, g, b);
        jdbc.update("UPDATE group_members SET joined_at = '2026-01-01T00:00:00Z' WHERE group_id = ? AND user_id <> ?", g, owner.id());
        leave(owner, g);
        assertEquals(Math.min(a.id(), b.id()), Json.id(Json.object(groupOf(a, g).get("owner")).get("id")));
    }

    // @spec GRP-MEM-005
    @Test
    void lastMemberLeavingDeletesTheGroup() {
        Member owner = member("Last One Out");
        Member invited = member("Never Answered");
        long g = group(owner, "Doomed");
        befriend(owner, invited);
        invite(owner, g, invited);
        String t = groupLinkToken(owner, g);
        assertEquals(204, leave(owner, g).status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM groups WHERE id = ?", Integer.class, g));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM group_invitations WHERE group_id = ?", Integer.class, g));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM group_removals WHERE group_id = ?", Integer.class, g));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM group_dismissed_suggestions WHERE group_id = ?", Integer.class, g));
        assertTrue(Json.array(groups(invited).get("invitations")).isEmpty());
        assertError(410, "invitation_gone", acceptToken(invited, t));
    }

    // @spec GRP-MEM-006
    @Test
    void rejoiningByInvitationForgetsTheRemoval() {
        Member owner = member("Forgiving Owner");
        Member back = member("Comes Back");
        long g = group(owner, "Second Chances");
        join(owner, g, back);
        removeMember(owner, g, back);
        Browser.Response inv = invite(owner, g, back);
        assertEquals(201, inv.status(), inv.body());
        assertEquals(200, answer(back, invitationId(inv), "accept").status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM group_removals WHERE group_id = ? AND user_id = ?", Integer.class, g, back.id()));
    }
}
