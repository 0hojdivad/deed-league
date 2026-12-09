package deedleague.groups;

import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A friends group's invite link, through the API and the served HTML. */
class GroupLinkTest extends GroupTest {

    private static String og(String html, String property) {
        Matcher m = Pattern.compile("<meta\\s+property=\"og:" + property + "\"\\s+content=\"([^\"]*)\"").matcher(html);
        return m.find() ? m.group(1) : null;
    }

    private static String url(Browser.Response r) {
        assertEquals(200, r.status(), r.body());
        return (String) Json.object(r.body()).get("url");
    }

    // @spec GRP-LINK-001
    @Test
    void ownerGetsTheGroupLink() {
        Member owner = member("Link Owner");
        long g = group(owner, "Linkable");
        String link = url(groupLink(owner, g));
        assertTrue(link.matches("https?://[^/]+/join/[A-Za-z0-9_-]{22}"), link);
        assertEquals(link, url(groupLink(owner, g)), "asking again made a new link");
        assertNotEquals(token(link), token(inviteLink(owner)), "the group link is the owner's personal link");
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM invitations WHERE kind = 'group' AND group_id = ? AND ended_at IS NULL",
                Integer.class, g));
    }

    // @spec GRP-LINK-002
    @Test
    void resettingTheLink() {
        Member owner = member("Link Resetter");
        Member late = member("Late With Old Link");
        long g = group(owner, "Reset Group");
        String old = url(groupLink(owner, g));
        String fresh = url(post(owner, "/api/groups/" + g + "/invite-link/reset", null));
        assertNotEquals(old, fresh);
        assertEquals(fresh, url(groupLink(owner, g)));
        assertError(410, "invitation_gone", acceptToken(late, token(old)));
        assertEquals(200, acceptToken(late, token(fresh)).status());
    }

    // @spec GRP-LINK-003
    @Test
    void inviterIsTheCurrentOwner() {
        Member owner = member("First Link Owner");
        Member next = member("Next Link Owner");
        long g = group(owner, "Handed On");
        String t = groupLinkToken(owner, g);
        join(owner, g, next);
        leave(owner, g);
        Map<String, Object> inv = Json.object(browser().get("/api/invitations/" + t).body());
        assertEquals(next.id(), Json.id(Json.object(inv.get("inviter")).get("id")));
        assertEquals(t, groupLinkToken(next, g), "the link did not pass to the new owner");
    }

    // @spec GRP-LINK-004, FRND-INV-002
    @Test
    void linkIsDescribedToAnyone() {
        Member owner = member("Described Owner");
        long g = group(owner, "Described Group");
        Browser.Response r = browser().get("/api/invitations/" + groupLinkToken(owner, g));
        assertEquals(200, r.status(), r.body());
        Map<String, Object> inv = Json.object(r.body());
        assertEquals("group", inv.get("kind"));
        assertEquals(owner.id(), Json.id(Json.object(inv.get("inviter")).get("id")));
        assertEquals(g, Json.id(Json.object(inv.get("group")).get("id")));
        assertEquals("Described Group", Json.object(inv.get("group")).get("name"));
        assertFalse(inv.containsKey("deed"));
    }

    // @spec GRP-LINK-005, GRP-LINK-006
    @Test
    void joiningByLinkAlsoMakesFriendsWithTheOwner() {
        Member owner = member("Welcoming Owner");
        Member guest = member("Link Guest");
        long g = group(owner, "Open Door");
        Browser.Response r = acceptToken(guest, groupLinkToken(owner, g));
        assertEquals(200, r.status(), r.body());
        Map<String, Object> body = Json.object(r.body());
        assertEquals(owner.id(), Json.id(Json.object(body.get("inviter")).get("id")));
        assertEquals(g, Json.id(Json.object(body.get("group")).get("id")));
        assertTrue(memberIds(owner, g).contains(guest.id()));
        assertTrue(friendIds(guest).contains(owner.id()));
    }

    // @spec GRP-LINK-005
    @Test
    void existingFriendJoinsByLink() {
        Member owner = member("Friendly Link Owner");
        Member pal = member("Old Pal");
        befriend(owner, pal);
        long g = group(owner, "Pals");
        assertEquals(200, acceptToken(pal, groupLinkToken(owner, g)).status());
        assertTrue(memberIds(owner, g).contains(pal.id()));
        assertEquals(List.of(owner.id()), friendIds(pal));
    }

    // @spec GRP-LINK-006
    @Test
    void ownerWhoRemovedTheVisitorDoesNotBecomeTheirFriend() {
        Member owner = member("Unfriending Owner");
        Member exFriend = member("Ex Friend Joiner");
        befriend(owner, exFriend);
        delete(owner, "/api/friends/" + exFriend.id());
        long g = group(owner, "Still Open");
        assertEquals(200, acceptToken(exFriend, groupLinkToken(owner, g)).status());
        assertTrue(memberIds(owner, g).contains(exFriend.id()));
        assertFalse(friendIds(exFriend).contains(owner.id()));
    }

    // @spec GRP-LINK-006
    @Test
    void friendshipIsWithTheCurrentOwner() {
        Member founder = member("Founding Link Owner");
        Member heir = member("Heir Link Owner");
        Member guest = member("Heir Guest");
        long g = group(founder, "Inherited");
        String t = groupLinkToken(founder, g);
        join(founder, g, heir);
        leave(founder, g);
        assertEquals(200, acceptToken(guest, t).status());
        assertEquals(List.of(heir.id()), friendIds(guest));
    }

    // @spec GRP-LINK-007, FRND-INV-007
    @Test
    void membersCannotJoinAgain() {
        Member owner = member("Own Link Clicker");
        Member inside = member("Inside Clicker");
        long g = group(owner, "Joined Already");
        join(owner, g, inside);
        String t = groupLinkToken(owner, g);
        assertError(409, "already_member", acceptToken(owner, t));
        assertError(409, "already_member", acceptToken(inside, t));
    }

    // @spec GRP-LINK-008
    @Test
    void removedMemberCannotUseTheLink() {
        Member owner = member("Barring Owner");
        Member barred = member("Barred Member");
        long g = group(owner, "Barred");
        join(owner, g, barred);
        removeMember(owner, g, barred);
        String t = groupLinkToken(owner, g);
        assertError(410, "invitation_gone", barred.http().get("/api/invitations/" + t));
        assertError(410, "invitation_gone", acceptToken(barred, t));
        assertFalse(memberIds(owner, g).contains(barred.id()));
    }

    // @spec GRP-LINK-009
    @Test
    void deletedGroupsLinkStops() {
        Member owner = member("Deleting Link Owner");
        long g = group(owner, "Gone Soon");
        String t = groupLinkToken(owner, g);
        leave(owner, g);
        assertError(410, "invitation_gone", browser().get("/api/invitations/" + t));
    }

    // @spec GRP-LINK-010, FRND-MSG-004
    @Test
    void linkPreview() {
        Member owner = member("Dave Group");
        long g = group(owner, "Five-a-side");
        String html = browser().get("/join/" + groupLinkToken(owner, g)).body();
        assertEquals("Dave Group invites you to join Five-a-side", og(html, "title"));
        assertEquals("Join Five-a-side on DeedLeague and see who does the most for each other.", og(html, "description"));
    }

    // @spec GRP-LINK-010
    @Test
    void groupNameIsEscapedInTheHtml() {
        Member owner = member("Escaping Owner");
        long g = group(owner, "<b>Bold</b> & 'Co'");
        String html = browser().get("/join/" + groupLinkToken(owner, g)).body();
        assertFalse(html.contains("<b>Bold</b>"), "group name inserted unescaped");
        assertTrue(html.contains("&lt;b&gt;Bold&lt;/b&gt; &amp; &#39;Co&#39;"), "group name not escaped");
    }

    // @spec FRND-MSG-005
    @Test
    void deadGroupLinkNamesNoGroup() {
        Member owner = member("Dead Link Owner");
        long g = group(owner, "Zanzibar Rovers");
        String t = groupLinkToken(owner, g);
        post(owner, "/api/groups/" + g + "/invite-link/reset", null);
        String html = browser().get("/join/" + t).body();
        assertFalse(html.contains("Zanzibar Rovers"), "a dead group link's page names the group");
        assertFalse(html.contains("Dead Link Owner"));
        assertNull(og(html, "title"));
    }

    // @spec FRND-INV-010
    @Test
    void joiningByLinkSettlesAPendingFriendRequest() {
        Member hub = member("Group Request Hub");
        Member owner = member("Group Request Owner");
        Member guest = member("Group Request Guest");
        befriend(hub, owner);
        befriend(hub, guest);
        Browser.Response sent = post(guest, "/api/friend-requests", "{\"userId\":" + owner.id() + "}");
        assertEquals(201, sent.status(), sent.body());
        long g = group(owner, "Settling");
        assertEquals(200, acceptToken(guest, groupLinkToken(owner, g)).status());
        assertEquals("accepted", jdbc.queryForObject("SELECT status FROM friend_requests WHERE id = ?", String.class,
                Json.id(Json.object(sent.body()).get("id"))));
    }
}
