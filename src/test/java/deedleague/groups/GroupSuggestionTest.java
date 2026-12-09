package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Suggestions of whom to invite into a friends group. */
class GroupSuggestionTest extends GroupTest {

    // @spec GRP-SUGG-001
    @Test
    void friendsOfTwoMembersAreSuggestedToTheirFriendsInside() {
        Member me = member("Suggesting Owner");
        Member mate = member("Suggesting Mate");
        Member outsiderMember = member("Unconnected Member");
        Member both = member("Friend Of Both");
        Member onlyMine = member("Friend Of Mine Only");
        Member mateOnly = member("Mate Only Pal");
        long g = group(me, "Suggesting");
        join(me, g, mate);
        join(me, g, outsiderMember);
        befriend(me, both);
        befriend(mate, both);
        befriend(me, onlyMine);
        befriend(mate, mateOnly);
        befriend(outsiderMember, mateOnly);

        Browser.Response r = me.http().get("/api/groups/" + g + "/suggestions");
        assertEquals(200, r.status(), r.body());
        List<Map<String, Object>> s = Json.array(r.body());
        assertEquals(List.of(both.id()), s.stream().map(u -> Json.id(u.get("id"))).toList(),
                "only my friends who are friends with two members");
        assertEquals(2, ((Number) s.get(0).get("memberFriends")).intValue());
        assertTrue(s.get(0).containsKey("displayName") && s.get(0).containsKey("pictureUrl"));
        assertFalse(groupSuggestionIds(outsiderMember, g).contains(both.id()), "suggested to a member who is not their friend");
        assertEquals(List.of(mateOnly.id()), groupSuggestionIds(outsiderMember, g));
    }

    // @spec GRP-SUGG-001
    @Test
    void atMostTwenty() {
        Member me = member("Many Suggestions Owner");
        Member mate = member("Many Suggestions Mate");
        long g = group(me, "Many");
        join(me, g, mate);
        for (int i = 0; i < 21; i++) {
            Member p = member("Popular " + i);
            befriend(me, p);
            befriend(mate, p);
        }
        assertEquals(20, groupSuggestionIds(me, g).size());
    }

    // @spec GRP-SUGG-002
    @Test
    void exclusions() {
        Member me = member("Excluding Owner");
        Member mate = member("Excluding Mate");
        Member invited = member("Pending Invitee");
        Member decliner = member("Group Decliner");
        Member removed = member("Group Removed");
        Member dismissed = member("Group Dismissed");
        Member inside = member("Group Insider");
        Member shown = member("Still Shown");
        long g = group(me, "Excluding");
        join(me, g, mate);
        for (Member p : List.of(invited, decliner, removed, dismissed, inside, shown)) {
            befriend(me, p);
            befriend(mate, p);
        }
        invite(me, g, invited);
        answer(decliner, invitationId(invite(me, g, decliner)), "decline");
        join(me, g, removed);
        removeMember(me, g, removed);
        join(me, g, inside);
        post(me, "/api/groups/" + g + "/suggestions/" + dismissed.id() + "/dismiss", null);
        assertEquals(List.of(shown.id()), groupSuggestionIds(me, g));
        assertTrue(groupSuggestionIds(mate, g).contains(dismissed.id()), "a dismissal hid the suggestion from another member");
    }

    // @spec GRP-SUGG-002
    @Test
    void declinerIsSuggestedAgainAfterJoiningAndLeaving() {
        Member me = member("Second Look Owner");
        Member mate = member("Second Look Mate");
        Member waverer = member("Second Look Waverer");
        long g = group(me, "Second Look");
        join(me, g, mate);
        befriend(me, waverer);
        befriend(mate, waverer);
        answer(waverer, invitationId(invite(me, g, waverer)), "decline");
        acceptToken(waverer, groupLinkToken(me, g));
        leave(waverer, g);
        assertTrue(groupSuggestionIds(me, g).contains(waverer.id()));
    }

    // @spec GRP-SUGG-003
    @Test
    void orderedByMemberFriendsThenName() {
        Member me = member("Ordering Owner");
        Member m2 = member("Ordering Two");
        Member m3 = member("Ordering Three");
        Member three = member("zed three");
        Member twoB = member("Bea Two");
        Member twoA = member("al Two");
        long g = group(me, "Ordering");
        join(me, g, m2);
        join(me, g, m3);
        for (Member p : List.of(three, twoB, twoA)) {
            befriend(me, p);
            befriend(m2, p);
        }
        befriend(m3, three);
        assertEquals(List.of(three.id(), twoA.id(), twoB.id()), groupSuggestionIds(me, g));
    }

    // @spec GRP-SUGG-004
    @Test
    void dismissingIsPerGroup() {
        Member me = member("Dismissing Owner");
        Member mate = member("Dismissing Mate");
        Member p = member("Dismissed Here Only");
        long g1 = group(me, "Here");
        long g2 = group(me, "There");
        join(me, g1, mate);
        join(me, g2, mate);
        befriend(me, p);
        befriend(mate, p);
        Browser.Response r = post(me, "/api/groups/" + g1 + "/suggestions/" + p.id() + "/dismiss", null);
        assertEquals(204, r.status(), r.body());
        assertFalse(groupSuggestionIds(me, g1).contains(p.id()));
        assertTrue(groupSuggestionIds(me, g2).contains(p.id()));
    }
}
