package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Members inviting their friends into friends groups. */
class GroupInvitationTest extends GroupTest {

    private String invitationStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM group_invitations WHERE id = ?", String.class, id);
    }

    private static List<Long> pendingInvitationIds(Member m) {
        return Json.array(groups(m).get("invitations")).stream().map(i -> Json.id(i.get("id"))).toList();
    }

    // @spec GRP-INV-001
    @Test
    void invitingAFriend() {
        Member owner = member("Inviting Owner");
        Member member = member("Inviting Member");
        Member friend = member("Invited Friend");
        long g = group(owner, "Invitational");
        join(owner, g, member);
        befriend(member, friend);
        Browser.Response r = invite(member, g, friend);
        assertEquals(201, r.status(), r.body());
        Map<String, Object> inv = Json.object(r.body());
        assertEquals(g, Json.id(Json.object(inv.get("group")).get("id")));
        assertEquals(member.id(), Json.id(Json.object(inv.get("from")).get("id")));
        assertEquals(List.of(invitationId(r)), pendingInvitationIds(friend));
        assertEquals("pending", invitationStatus(invitationId(r)));
    }

    // @spec GRP-INV-002
    @Test
    void whoCannotBeInvited() {
        Member owner = member("Picky Owner");
        Member stranger = member("Not A Friend");
        Member inside = member("Already Inside");
        Member refuser = member("Refuser");
        long g = group(owner, "Picky");
        join(owner, g, inside);
        assertError(404, "not_friends", invite(owner, g, stranger));
        assertError(404, "not_friends", post(owner, "/api/groups/" + g + "/invitations", "{\"userId\":" + owner.id() + "}"));
        assertError(409, "already_member", invite(owner, g, inside));
        befriend(owner, refuser);
        long inv = invitationId(invite(owner, g, refuser));
        assertEquals(204, answer(refuser, inv, "decline").status());
        assertError(409, "not_invitable", invite(owner, g, refuser));
        Member other = member("Other Inviter");
        join(owner, g, other);
        befriend(other, refuser);
        assertError(409, "not_invitable", invite(other, g, refuser));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM group_invitations WHERE group_id = ? AND invited_id = ? AND status = 'pending'",
                Integer.class, g, refuser.id()));
    }

    // @spec GRP-INV-002
    @Test
    void declinedPersonCanBeInvitedAgainAfterJoiningAndLeaving() {
        Member owner = member("Patient Owner");
        Member waverer = member("Waverer");
        long g = group(owner, "Patient");
        befriend(owner, waverer);
        answer(waverer, invitationId(invite(owner, g, waverer)), "decline");
        assertEquals(200, acceptToken(waverer, groupLinkToken(owner, g)).status());
        leave(waverer, g);
        assertEquals(201, invite(owner, g, waverer).status());
    }

    // @spec GRP-INV-003
    @Test
    void invitingTwiceKeepsOneInvitation() {
        Member owner = member("Double Inviter");
        Member second = member("Second Inviter");
        Member friend = member("Twice Invited");
        long g = group(owner, "Doubled");
        join(owner, g, second);
        befriend(owner, friend);
        befriend(second, friend);
        long first = invitationId(invite(owner, g, friend));
        Browser.Response again = invite(second, g, friend);
        assertEquals(200, again.status(), again.body());
        assertEquals(first, invitationId(again));
        assertEquals(List.of(first), pendingInvitationIds(friend));
    }

    // @spec GRP-INV-004
    @Test
    void accepting() {
        Member owner = member("Accepted Owner");
        Member friend = member("Accepter");
        long g = group(owner, "Welcoming");
        befriend(owner, friend);
        long inv = invitationId(invite(owner, g, friend));
        Browser.Response r = answer(friend, inv, "accept");
        assertEquals(200, r.status(), r.body());
        assertEquals(g, Json.id(Json.object(r.body()).get("id")));
        assertTrue(memberIds(owner, g).contains(friend.id()));
        assertEquals("accepted", invitationStatus(inv));
    }

    // @spec GRP-INV-005
    @Test
    void decliningIsSilent() {
        Member owner = member("Declined Owner");
        Member friend = member("Decliner Of Groups");
        long g = group(owner, "Unwanted");
        befriend(owner, friend);
        long inv = invitationId(invite(owner, g, friend));
        Browser.Response r = answer(friend, inv, "decline");
        assertEquals(204, r.status(), r.body());
        assertEquals("declined", invitationStatus(inv));
        assertFalse(memberIds(owner, g).contains(friend.id()));
        assertFalse(groupOf(owner, g).toString().contains("declined"));
        assertTrue(pendingInvitationIds(friend).isEmpty());
    }

    // @spec GRP-INV-006
    @Test
    void answeringSomeoneElsesOrAnsweredInvitation() {
        Member owner = member("Answer Owner");
        Member friend = member("Rightful Invitee");
        Member nosy = member("Nosy Answerer");
        long g = group(owner, "Answered");
        befriend(owner, friend);
        long inv = invitationId(invite(owner, g, friend));
        assertError(404, "no_such_invitation", answer(nosy, inv, "accept"));
        assertError(404, "no_such_invitation", answer(owner, inv, "accept"));
        assertError(404, "no_such_invitation", answer(nosy, 999_999_999L, "decline"));
        assertEquals(200, answer(friend, inv, "accept").status());
        assertError(404, "no_such_invitation", answer(friend, inv, "decline"));
        assertFalse(memberIds(owner, g).contains(nosy.id()));
    }

    // @spec GRP-INV-007
    @Test
    void joiningByLinkCancelsPendingInvitations() {
        Member owner = member("Cancel Owner");
        Member friend = member("Link Joiner");
        long g = group(owner, "Linked");
        befriend(owner, friend);
        long inv = invitationId(invite(owner, g, friend));
        assertEquals(200, acceptToken(friend, groupLinkToken(owner, g)).status());
        assertEquals("cancelled", invitationStatus(inv));
        assertTrue(pendingInvitationIds(friend).isEmpty());
    }

    // @spec GRP-INV-008
    @Test
    void refusedAcceptLeavesTheInvitationPending() {
        Member owner = member("Pending Full Owner");
        Member friend = member("Kept Waiting");
        long g = group(owner, "Squeezed");
        befriend(owner, friend);
        long inv = invitationId(invite(owner, g, friend));
        fillWithStrangers(g, 49);
        assertError(409, "group_full", answer(friend, inv, "accept"));
        assertEquals("pending", invitationStatus(inv));
        assertEquals(List.of(inv), pendingInvitationIds(friend));
    }

    // @spec GRP-INV-009
    @Test
    void invitationOutlivesItsInviterLeavingOrUnfriending() {
        Member owner = member("Lasting Owner");
        Member inviter = member("Fleeting Inviter");
        Member a = member("Invited A");
        Member b = member("Invited B");
        long g = group(owner, "Lasting");
        join(owner, g, inviter);
        befriend(inviter, a);
        befriend(inviter, b);
        long invA = invitationId(invite(inviter, g, a));
        long invB = invitationId(invite(inviter, g, b));
        assertEquals(204, delete(inviter, "/api/friends/" + b.id()).status());
        assertEquals(204, leave(inviter, g).status());
        assertEquals("pending", invitationStatus(invA));
        assertEquals("pending", invitationStatus(invB));
        assertEquals(200, answer(a, invA, "accept").status());
        assertEquals(200, answer(b, invB, "accept").status());
    }
}
