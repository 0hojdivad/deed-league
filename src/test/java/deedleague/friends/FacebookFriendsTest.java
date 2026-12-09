package deedleague.friends;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import deedleague.support.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Connecting the Facebook friend list, driven through the fake Facebook: {@code /friends/facebook}
 * redirects to the login dialog, which answers at once (see {@link FakeFacebook}); following the
 * redirects lands on {@code /friends?facebook=found|failed}.
 */
class FacebookFriendsTest extends AppTest {

    @AfterEach
    void healFacebook() {
        facebook.failFriends(false);
        facebook.failTokens(false);
    }

    /** Runs the flow for {@code m}, with Facebook answering as {@code answeredBy} (null: the person cancels). */
    private Browser.Response connect(Member m, FakeFacebook.Person answeredBy) {
        if (answeredBy != null) {
            facebook.approveNextDialog(answeredBy);
        }
        Browser.Response r = m.http().get("/friends/facebook");
        for (int hops = 0; hops < 10 && r.status() / 100 == 3; hops++) {
            String location = r.location();
            if (location.startsWith("/friends?") || location.equals("/")) {
                return r;
            }
            r = m.http().get(location);
        }
        return r;
    }

    private static List<Map<String, Object>> facebookSuggestions(Member m) {
        return Json.array(m.http().get("/api/suggestions").body()).stream().filter(s -> "facebook".equals(s.get("source"))).toList();
    }

    // @spec FRND-FB-001
    @Test
    void asksFacebookForUserFriends() {
        Member m = member("Asker FB");
        Browser.Response r = m.http().get("/friends/facebook");
        for (int hops = 0; hops < 5 && r.status() / 100 == 3 && !r.location().contains("/dialog/oauth"); hops++) {
            r = m.http().get(r.location());
        }
        assertEquals(302, r.status());
        URI dialog = URI.create(r.location());
        assertTrue(dialog.getPath().endsWith("/dialog/oauth"), "not sent to Facebook's dialog: " + r.location());
        Set<String> scopes = new HashSet<>(Arrays.asList(FakeFacebook.form(dialog.getRawQuery()).get("scope").split("[ ,]")));
        assertEquals(Set.of("public_profile", "user_friends"), scopes);
    }

    // @spec FRND-FB-002, FRND-SUGG-002, FRND-SUGG-004, FRND-SUGG-005
    @Test
    void matchedFacebookFriendsBecomeSuggestionsAcrossPages() {
        Member me = member("FB Connector");
        Member a = member("Zoe Facebook");
        Member b = member("Amy Facebook");
        Member c = member("Cal Facebook");
        Member hub = member("FB Hub");
        Member fof = member("Aaron Friendly");
        befriend(me, hub);
        befriend(hub, fof);
        // Five Facebook friends over three pages; two of them are not on DeedLeague.
        facebook.setFriends(me.facebook().id(), List.of(a.facebook().id(), "fb-not-here-1", b.facebook().id(), "fb-not-here-2", c.facebook().id()));
        Browser.Response r = connect(me, me.facebook());
        assertEquals("/friends?facebook=found", r.location());

        List<Map<String, Object>> all = Json.array(me.http().get("/api/suggestions").body());
        assertEquals(List.of(b.id(), c.id(), a.id(), fof.id()), all.stream().map(s -> Json.id(s.get("id"))).toList(),
                "Facebook friends first by shared friends then name, then friends of friends");
        assertEquals(List.of("facebook", "facebook", "facebook", "friends"), all.stream().map(s -> s.get("source")).toList());
    }

    // @spec FRND-FB-002
    @Test
    void connectingAgainReplacesTheMatches() {
        Member me = member("FB Refresher");
        Member a = member("Old FB Friend");
        Member b = member("New FB Friend");
        facebook.setFriends(me.facebook().id(), List.of(a.facebook().id()));
        connect(me, me.facebook());
        facebook.setFriends(me.facebook().id(), List.of(b.facebook().id()));
        assertEquals("/friends?facebook=found", connect(me, me.facebook()).location());
        assertEquals(List.of(b.id()), facebookSuggestions(me).stream().map(s -> Json.id(s.get("id"))).toList());
    }

    // @spec FRND-FB-003
    @Test
    void failuresKeepTheOldMatches() {
        Member me = member("FB Failer");
        Member a = member("Kept FB Friend");
        facebook.setFriends(me.facebook().id(), List.of(a.facebook().id()));
        connect(me, me.facebook());

        assertEquals("/friends?facebook=failed", connect(me, null).location(), "declined permission");
        facebook.failFriends(true);
        assertEquals("/friends?facebook=failed", connect(me, me.facebook()).location(), "friends request failed");
        facebook.failFriends(false);
        facebook.failTokens(true);
        assertEquals("/friends?facebook=failed", connect(me, me.facebook()).location(), "code exchange failed");
        assertEquals(List.of(a.id()), facebookSuggestions(me).stream().map(s -> Json.id(s.get("id"))).toList());
    }

    // @spec FRND-FB-004
    @Test
    void tokenIsNotStored() {
        Member me = member("FB Token Check");
        facebook.setFriends(me.facebook().id(), List.of());
        int before = facebook.requests().size();
        connect(me, me.facebook());
        String token = facebook.requestsAfter(before).stream()
                .filter(r -> r.path().endsWith("/me/friends") || r.path().endsWith("/me"))
                .map(r -> r.authorization() != null ? r.authorization().substring("Bearer ".length())
                        : FakeFacebook.form(r.query()).get("access_token"))
                .findFirst().orElseThrow(() -> new AssertionError("the application never read the friends"));
        List<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);
        for (String table : tables) {
            Long hits = jdbc.queryForObject("SELECT count(*) FROM \"" + table + "\" t WHERE position(? IN row_to_json(t)::text) > 0", Long.class, token);
            assertEquals(0L, hits, "the Facebook token is stored in " + table);
        }
        Long inSessions = jdbc.queryForObject("SELECT count(*) FROM spring_session_attributes WHERE position(convert_to(?, 'UTF8') IN attribute_bytes) > 0",
                Long.class, token);
        assertEquals(0L, inSessions, "the Facebook token is stored in a session");
    }

    // @spec FRND-FB-005, FRND-FB-007
    @Test
    void anotherFacebookAccountChangesNothing() {
        Member me = member("FB Owner");
        Member intruder = member("FB Intruder");
        Member theirFriend = member("Intruder Pal");
        facebook.setFriends(intruder.facebook().id(), List.of(theirFriend.facebook().id()));
        assertEquals("/friends?facebook=failed", connect(me, intruder.facebook()).location());
        assertEquals(me.id(), Json.id(Json.object(me.http().get("/api/me").body()).get("id")), "the signed-in person changed");
        assertFalse(suggestionIds(me).contains(theirFriend.id()), "matches stored from another person's Facebook account");
    }

    // @spec FRND-FB-005
    @Test
    void ownAccountLeavesTheSessionAsItWas() {
        Member me = member("FB Same Session");
        facebook.setFriends(me.facebook().id(), List.of());
        connect(me, me.facebook());
        assertEquals(me.id(), Json.id(Json.object(me.http().get("/api/me").body()).get("id")));
    }

    // @spec FRND-FB-006
    @Test
    void notSignedInGoesHome() {
        Browser.Response r = browser().get("/friends/facebook");
        assertEquals(302, r.status());
        assertEquals("/", URI.create(r.location()).getPath());
    }
}
