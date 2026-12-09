package deedleague.friends;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Friendships and personal links through the API.
 *
 * <p>Contract: {@code GET /api/invite-link} and {@code POST /api/invite-link/reset} answer
 * {@code {"url": "<base>/join/<token>"}}; users appear as {@code {"id", "displayName", "pictureUrl"}}.
 */
class FriendshipApiTest extends AppTest {

    static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{22}");

    private static String sha256Hex(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
    }

    // @spec FRND-SHIP-001, FRND-SHIP-002
    @Test
    void friendshipIsSymmetricalAndListedByName() {
        Member ann = member("Ann Friendly");
        Member zed = member("Zed Last");
        Member bob = member("Bob Middle");
        befriend(ann, zed);
        befriend(ann, bob);

        Browser.Response r = ann.http().get("/api/friends");
        assertEquals(200, r.status());
        List<Map<String, Object>> friends = Json.array(r.body());
        assertEquals(List.of("Bob Middle", "Zed Last"), friends.stream().map(f -> f.get("displayName")).toList());
        assertEquals(Set.of("id", "displayName", "pictureUrl"), friends.get(0).keySet());
        assertEquals(List.of(ann.id()), friendIds(zed));
        assertEquals(List.of(ann.id()), friendIds(bob));

        Long rows = jdbc.queryForObject("SELECT count(*) FROM friendships WHERE (user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?)",
                Long.class, ann.id(), zed.id(), zed.id(), ann.id());
        assertEquals(1L, rows, "a friendship is held once");
    }

    // @spec FRND-SHIP-003
    @Test
    void removingEndsTheFriendshipForBoth() {
        Member a = member("Remover");
        Member b = member("Removed");
        befriend(a, b);
        assertEquals(204, a.http().sendWithCsrf("DELETE", "/api/friends/" + b.id(), null).status());
        assertEquals(List.of(), friendIds(a));
        assertEquals(List.of(), friendIds(b));
    }

    // @spec FRND-SHIP-004
    @Test
    void removingSomeoneWhoIsNotAFriendIs404() {
        Member a = member("Lonely");
        Member b = member("Stranger");
        Browser.Response r = a.http().sendWithCsrf("DELETE", "/api/friends/" + b.id(), null);
        assertEquals(404, r.status());
        assertEquals("not_friends", Json.object(r.body()).get("error"));
    }

    // @spec FRND-SHIP-005
    @Test
    void friendsCanBecomeFriendsAgain() {
        Member a = member("Again A");
        Member b = member("Again B");
        befriend(a, b);
        b.http().sendWithCsrf("DELETE", "/api/friends/" + a.id(), null);
        // b removed a; a may invite b again (b's own link stays closed to a).
        befriend(a, b);
        assertEquals(List.of(b.id()), friendIds(a));
    }

    // @spec FRND-LINK-001, FRND-LINK-002
    @Test
    void personalLinkIsMadeOnceAndHasARandomToken() {
        Member a = member("Linker");
        String first = inviteLink(a);
        assertTrue(first.startsWith("http://localhost:" + port() + "/join/"), first);
        String token = token(first);
        assertTrue(TOKEN.matcher(token).matches(), "token is not 22 base64url characters: " + token);
        assertEquals(16, Base64.getUrlDecoder().decode(token).length, "token is not 128 bits");
        assertEquals(first, inviteLink(a), "a second request made a new link");
        assertNotEquals(token, token(inviteLink(member("Other Linker"))));
    }

    // @spec FRND-LINK-002
    @Test
    void tokenIsDerivedFromTheSecretIdAndSalt() throws Exception {
        // Contract: HMAC-SHA256 keyed with LINK_SECRET's UTF-8 bytes, over the invitation's ID as 8
        // big-endian bytes followed by its 16-byte salt; the first 16 bytes, base64url without padding.
        Member a = member("Derived");
        String token = token(inviteLink(a));
        Map<String, Object> row = jdbc.queryForMap("SELECT id, salt FROM invitations WHERE inviter_id = ? AND kind = 'personal'", a.id());
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(LINK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update(java.nio.ByteBuffer.allocate(8).putLong(Json.id(row.get("id"))).array());
        byte[] salt = (byte[]) row.get("salt");
        assertEquals(16, salt.length);
        byte[] expected = java.util.Arrays.copyOf(mac.doFinal(salt), 16);
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(expected), token);
    }

    // @spec FRND-LINK-003
    @Test
    void onlyTheTokenHashIsStored() throws Exception {
        Member a = member("Hashed");
        String token = token(inviteLink(a));
        String dump = String.join("\n", jdbc.queryForList("SELECT row_to_json(i)::text FROM invitations i", String.class));
        assertFalse(dump.contains(token), "the token is stored in invitations");
        assertFalse(dump.contains(LINK_SECRET), "the link secret is stored in invitations");
        Long withHash = jdbc.queryForObject("SELECT count(*) FROM invitations WHERE encode(token_hash, 'hex') = ?", Long.class, sha256Hex(token));
        assertEquals(1L, withHash, "no invitation stores the token's SHA-256 hash");
    }

    // @spec FRND-LINK-004
    @Test
    void aPersonalLinkWorksForManyPeople() {
        Member host = member("Popular");
        String token = token(inviteLink(host));
        for (int i = 0; i < 3; i++) {
            Member guest = member("Guest " + i);
            assertEquals(200, guest.http().sendWithCsrf("POST", "/api/invitations/" + token + "/accept", null).status());
        }
        assertEquals(3, friendIds(host).size());
    }

    // @spec FRND-LINK-005
    @Test
    void resetReplacesTheLink() {
        Member host = member("Resetter");
        String old = inviteLink(host);
        Browser.Response r = host.http().sendWithCsrf("POST", "/api/invite-link/reset", null);
        assertEquals(200, r.status());
        String fresh = (String) Json.object(r.body()).get("url");
        assertNotEquals(old, fresh);
        assertEquals(fresh, inviteLink(host));
        Member late = member("Late Guest");
        assertEquals(410, late.http().sendWithCsrf("POST", "/api/invitations/" + token(old) + "/accept", null).status());
        assertEquals(200, late.http().sendWithCsrf("POST", "/api/invitations/" + token(fresh) + "/accept", null).status());
    }
}
