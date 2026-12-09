package deedleague.friends;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Suggestions: friends of friends here; Facebook matches in {@link FacebookFriendsTest}.
 *
 * <p>Contract: a suggestion is {@code {"id", "displayName", "pictureUrl", "source", "sharedFriends"}}.
 */
class SuggestionTest extends AppTest {

    private static List<Map<String, Object>> suggestions(Member m) {
        Browser.Response r = m.http().get("/api/suggestions");
        assertEquals(200, r.status(), r.body());
        return Json.array(r.body());
    }

    // @spec FRND-SUGG-001, FRND-SUGG-002, FRND-SUGG-004
    @Test
    void friendsOfFriendsAreSuggestedWithSharedCounts() {
        Member me = member("Suggestee");
        Member f1 = member("Friend One");
        Member f2 = member("Friend Two");
        Member fof = member("Mutual Pal");
        befriend(me, f1);
        befriend(me, f2);
        befriend(f1, fof);
        befriend(f2, fof);

        List<Map<String, Object>> s = suggestions(me);
        assertEquals(1, s.size(), "suggestions: " + s);
        Map<String, Object> pal = s.get(0);
        assertEquals(Set.of("id", "displayName", "pictureUrl", "source", "sharedFriends"), pal.keySet());
        assertEquals(fof.id(), Json.id(pal.get("id")));
        assertEquals("friends", pal.get("source"));
        assertEquals(2, ((Number) pal.get("sharedFriends")).intValue());
    }

    // @spec FRND-SUGG-003
    @Test
    void exclusions() {
        Member me = member("Excluder");
        Member hub = member("Excluder Hub");
        befriend(me, hub);
        Member friend = member("Already Friend");
        Member pendingOut = member("Pending Out");
        Member pendingIn = member("Pending In");
        Member dismissed = member("Dismissed One");
        Member removedByMe = member("Removed By Me");
        Member removedMe = member("Removed Me");
        Member declinedByMe = member("Declined By Me");
        Member iWasDeclined = member("Declined Me");
        Member kept = member("Still Suggested");
        for (Member m : List.of(friend, pendingOut, pendingIn, dismissed, removedByMe, removedMe, declinedByMe, iWasDeclined, kept)) {
            befriend(hub, m);
        }
        befriend(me, friend);
        befriend(me, removedByMe);
        me.http().sendWithCsrf("DELETE", "/api/friends/" + removedByMe.id(), null);
        befriend(me, removedMe);
        removedMe.http().sendWithCsrf("DELETE", "/api/friends/" + me.id(), null);
        me.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + pendingOut.id() + "}");
        pendingIn.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + me.id() + "}");
        me.http().sendWithCsrf("POST", "/api/suggestions/" + dismissed.id() + "/dismiss", null);
        long in = Json.id(Json.object(declinedByMe.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + me.id() + "}").body()).get("id"));
        me.http().sendWithCsrf("POST", "/api/friend-requests/" + in + "/decline", null);
        long out = Json.id(Json.object(me.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + iWasDeclined.id() + "}").body()).get("id"));
        iWasDeclined.http().sendWithCsrf("POST", "/api/friend-requests/" + out + "/decline", null);

        assertEquals(List.of(kept.id()), suggestionIds(me));
        assertFalse(suggestionIds(removedByMe).contains(me.id()), "removed person is suggested the remover");
        assertFalse(suggestionIds(removedMe).contains(me.id()), "remover is suggested the person removed");
        assertFalse(suggestionIds(declinedByMe).contains(me.id()), "the decliner is suggested to the declined sender");
        assertTrue(suggestionIds(dismissed).contains(me.id()), "a dismissal changed the dismissed person's suggestions");
    }

    // @spec FRND-SUGG-005
    @Test
    void orderedBySharedFriendsThenName() {
        Member me = member("Orderer");
        Member h1 = member("Order Hub 1");
        Member h2 = member("Order Hub 2");
        befriend(me, h1);
        befriend(me, h2);
        Member two = member("Zara Twice");
        Member oneB = member("Bea Once");
        Member oneA = member("Abe Once");
        befriend(h1, two);
        befriend(h2, two);
        befriend(h1, oneB);
        befriend(h1, oneA);
        assertEquals(List.of(two.id(), oneA.id(), oneB.id()), suggestionIds(me));
    }

    // @spec FRND-SUGG-001
    @Test
    void atMostFiftySuggestions() {
        Member me = member("Many Options");
        Member hub = member("Big Hub");
        befriend(me, hub);
        for (int i = 0; i < 55; i++) {
            befriend(hub, member(String.format("Option %02d", i)));
        }
        List<Map<String, Object>> s = suggestions(me);
        assertEquals(50, s.size());
        assertEquals("Option 00", s.get(0).get("displayName"));
        assertEquals("Option 49", s.get(49).get("displayName"));
    }

    /** Creates a friends group owned by {@code owner} and returns its link's token. */
    private static String groupLink(Member owner, String name) {
        Browser.Response g = owner.http().sendWithCsrf("POST", "/api/groups", "{\"name\":\"" + name + "\"}");
        assertEquals(201, g.status(), g.body());
        long id = Json.id(Json.object(g.body()).get("id"));
        return token((String) Json.object(owner.http().get("/api/groups/" + id + "/invite-link").body()).get("url"));
    }

    private static void joinByLink(Member m, String token) {
        Browser.Response r = m.http().sendWithCsrf("POST", "/api/invitations/" + token + "/accept", null);
        assertEquals(200, r.status(), r.body());
    }

    // @spec FRND-SUGG-001, FRND-SUGG-002, FRND-SUGG-004
    @Test
    void groupMatesAreSuggested() {
        Member owner = member("Mates Owner");
        Member me = member("Mate Me");
        Member mate = member("Mate Other");
        String t = groupLink(owner, "Mates");
        joinByLink(me, t);
        joinByLink(mate, t);
        Map<String, Object> s = suggestions(me).stream().filter(u -> Json.id(u.get("id")) == mate.id()).findFirst()
                .orElseThrow(() -> new AssertionError("group-mate not suggested"));
        assertEquals("group", s.get("source"));
        assertEquals(1, ((Number) s.get("sharedFriends")).intValue());

        Member lonelyOwner = member("Lonely Mates Owner");
        Member a = member("Lonely Mate A");
        Member b = member("Lonely Mate B");
        String t2 = groupLink(lonelyOwner, "Lonely");
        joinByLink(a, t2);
        joinByLink(b, t2);
        lonelyOwner.http().sendWithCsrf("DELETE", "/api/friends/" + a.id(), null);
        lonelyOwner.http().sendWithCsrf("DELETE", "/api/friends/" + b.id(), null);
        Map<String, Object> only = suggestions(a).stream().filter(u -> Json.id(u.get("id")) == b.id()).findFirst()
                .orElseThrow(() -> new AssertionError("a group-mate with no shared friends is not suggested"));
        assertEquals("group", only.get("source"));
        assertEquals(0, ((Number) only.get("sharedFriends")).intValue());
        assertFalse(suggestionIds(a).contains(lonelyOwner.id()), "a removed friend is suggested because of a group");
    }

    // @spec FRND-SUGG-005
    @Test
    void facebookThenGroupMatesThenTheRest() {
        Member owner = member("Order Group Owner");
        Member me = member("Order Group Me");
        Member mate = member("Order Group Mate");
        Member hub = member("Order Group Hub");
        Member fof = member("Aardvark Friend Of Friends");
        Member fb = member("Zebra Facebook Match");
        String t = groupLink(owner, "Ordered");
        joinByLink(me, t);
        joinByLink(mate, t);
        befriend(me, hub);
        befriend(hub, fof);
        befriend(owner, fof);
        jdbc.update("INSERT INTO facebook_friend_matches (user_id, friend_id, found_at) VALUES (?, ?, now())", me.id(), fb.id());
        assertEquals(List.of(fb.id(), mate.id(), fof.id()), suggestionIds(me));
    }

    // @spec FRND-SUGG-006
    @Test
    void dismissingHidesForTheDismisserOnly() {
        Member me = member("Dismisser");
        Member other = member("Other Viewer");
        Member hub = member("Dismiss Hub");
        Member target = member("Dismiss Target");
        befriend(hub, me);
        befriend(hub, other);
        befriend(hub, target);
        assertTrue(suggestionIds(me).contains(target.id()));
        assertEquals(204, me.http().sendWithCsrf("POST", "/api/suggestions/" + target.id() + "/dismiss", null).status());
        assertFalse(suggestionIds(me).contains(target.id()));
        assertTrue(suggestionIds(other).contains(target.id()));
        assertTrue(suggestionIds(target).contains(me.id()));
    }
}
