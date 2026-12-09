package deedleague.groups;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.Json;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Base for groups API tests.
 *
 * <p>Contract (groups design, API): a group from {@code GET /api/groups} is {@code {"id", "type",
 * "name", "owner", "memberCount", "partner"}}; {@code GET /api/groups/{id}} gives {@code {"id",
 * "type", "name", "owner", "members", "iAmOwner"}} with members as users plus {@code joinedAt};
 * {@code POST /api/groups} and accepting answer with the group as {@code GET /api/groups/{id}} does;
 * an invitation is {@code {"id", "group": {"id", "name"}, "from"}}; a proposal is {@code {"id",
 * "with"}} where {@code with} is the other person; a leaderboard row is {@code {"rank", "member",
 * "points", "deeds"}}.
 *
 * <p>Tests also read or fill these tables and columns: {@code groups (id)}, {@code group_members
 * (group_id, user_id, joined_at, spouse)}, {@code group_invitations (id, group_id, invited_id,
 * status)}, {@code group_removals (group_id, user_id)}, {@code group_dismissed_suggestions
 * (group_id)}, {@code spouse_proposals (id, partner_id, status)}, {@code invitations.group_id} and
 * {@code deeds.couple_deed}.
 */
public abstract class GroupTest extends AppTest {

    protected static String error(Browser.Response r) {
        return (String) Json.object(r.body()).get("error");
    }

    protected static void assertError(int status, String error, Browser.Response r) {
        assertEquals(status, r.status(), r.body());
        assertEquals(error, error(r), r.body());
    }

    protected static Browser.Response post(Member m, String path, String json) {
        return m.http().sendWithCsrf("POST", path, json);
    }

    protected static Browser.Response delete(Member m, String path) {
        return m.http().sendWithCsrf("DELETE", path, null);
    }

    protected static Browser.Response create(Member owner, String name) {
        return post(owner, "/api/groups", "{\"name\":" + (name == null ? "null" : quote(name)) + "}");
    }

    /** Creates a friends group and returns its ID. */
    protected static long group(Member owner, String name) {
        Browser.Response r = create(owner, name);
        assertEquals(201, r.status(), "creating a group: " + r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    protected static Browser.Response invite(Member from, long groupId, Member to) {
        return post(from, "/api/groups/" + groupId + "/invitations", "{\"userId\":" + to.id() + "}");
    }

    protected static long invitationId(Browser.Response r) {
        return Json.id(Json.object(r.body()).get("id"));
    }

    protected static Browser.Response answer(Member m, long invitationId, String how) {
        return post(m, "/api/group-invitations/" + invitationId + "/" + how, null);
    }

    /** Makes {@code joiner} a friend of {@code inviter} if needed, then invites them and accepts. */
    protected static void join(Member inviter, long groupId, Member joiner) {
        if (!friendIds(inviter).contains(joiner.id())) {
            befriend(inviter, joiner);
        }
        Browser.Response inv = invite(inviter, groupId, joiner);
        assertEquals(201, inv.status(), "inviting: " + inv.body());
        Browser.Response ok = answer(joiner, invitationId(inv), "accept");
        assertEquals(200, ok.status(), "accepting: " + ok.body());
    }

    protected static Map<String, Object> groups(Member m) {
        Browser.Response r = m.http().get("/api/groups");
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    protected static Browser.Response getGroup(Member m, long groupId) {
        return m.http().get("/api/groups/" + groupId);
    }

    protected static Map<String, Object> groupOf(Member m, long groupId) {
        Browser.Response r = getGroup(m, groupId);
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    protected static List<Long> memberIds(Member m, long groupId) {
        return Json.array(groupOf(m, groupId).get("members")).stream().map(u -> Json.id(u.get("id"))).toList();
    }

    protected static Browser.Response leave(Member m, long groupId) {
        return delete(m, "/api/groups/" + groupId + "/members/" + m.id());
    }

    protected static Browser.Response removeMember(Member owner, long groupId, Member who) {
        return delete(owner, "/api/groups/" + groupId + "/members/" + who.id());
    }

    protected static Browser.Response groupLink(Member m, long groupId) {
        return m.http().get("/api/groups/" + groupId + "/invite-link");
    }

    protected static String groupLinkToken(Member owner, long groupId) {
        Browser.Response r = groupLink(owner, groupId);
        assertEquals(200, r.status(), r.body());
        return token((String) Json.object(r.body()).get("url"));
    }

    protected static Browser.Response acceptToken(Member m, String token) {
        return post(m, "/api/invitations/" + token + "/accept", null);
    }

    protected static Browser.Response leaderboard(Member m, long groupId, String from) {
        return m.http().get("/api/groups/" + groupId + "/leaderboard" + (from == null ? "" : "?from=" + from));
    }

    /** The leaderboard rows, keyed by member ID: {@code [rank, points, deeds]}. */
    protected static Map<Long, List<Integer>> board(Member m, long groupId, String from) {
        Browser.Response r = leaderboard(m, groupId, from);
        assertEquals(200, r.status(), r.body());
        Map<Long, List<Integer>> rows = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : Json.array(r.body())) {
            rows.put(Json.id(Json.object(row.get("member")).get("id")), List.of(
                    ((Number) row.get("rank")).intValue(), ((Number) row.get("points")).intValue(),
                    ((Number) row.get("deeds")).intValue()));
        }
        return rows;
    }

    protected static Browser.Response propose(Member from, Member to) {
        return post(from, "/api/spouse-proposals", "{\"friendId\":" + to.id() + "}");
    }

    protected static Browser.Response answerProposal(Member m, long proposalId, String how) {
        return post(m, "/api/spouse-proposals/" + proposalId + "/" + how, null);
    }

    /** Makes the two friends if needed, then a spouse group of them; returns its ID. */
    protected static long spouses(Member a, Member b) {
        if (!friendIds(a).contains(b.id())) {
            befriend(a, b);
        }
        Browser.Response p = propose(a, b);
        assertEquals(201, p.status(), "proposing: " + p.body());
        Browser.Response ok = answerProposal(b, Json.id(Json.object(p.body()).get("id")), "accept");
        assertEquals(200, ok.status(), "accepting a proposal: " + ok.body());
        return Json.id(Json.object(ok.body()).get("id"));
    }

    protected static Map<String, Object> spouse(Member m) {
        Browser.Response r = m.http().get("/api/spouse");
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    /** Records a deed {@code doer} did for {@code recipient} on {@code day}, and has the recipient confirm it; returns its ID. */
    protected static long confirmedDeed(Member doer, Member recipient, int points, LocalDate day) {
        Browser.Response r = post(doer, "/api/deeds", "{\"friendId\":" + recipient.id() + ",\"iDidIt\":true,\"description\":\"Helped out\","
                + "\"points\":" + points + ",\"happenedOn\":\"" + day + "\"}");
        assertEquals(201, r.status(), "recording a deed: " + r.body());
        long id = Json.id(Json.object(r.body()).get("id"));
        Browser.Response c = post(recipient, "/api/deeds/" + id + "/confirm", null);
        assertEquals(200, c.status(), "confirming a deed: " + c.body());
        return id;
    }

    protected static long confirmedDeed(Member doer, Member recipient, int points) {
        return confirmedDeed(doer, recipient, points, LocalDate.now(ZoneOffset.UTC));
    }

    protected static LocalDate daysAgo(int n) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(n);
    }

    /** IDs of the member's suggestions for the group, in order. */
    protected static List<Long> groupSuggestionIds(Member m, long groupId) {
        Browser.Response r = m.http().get("/api/groups/" + groupId + "/suggestions");
        assertEquals(200, r.status(), r.body());
        return Json.array(r.body()).stream().map(u -> Json.id(u.get("id"))).toList();
    }

    /** Adds {@code count} made-up users straight to the group in the database, to fill it quickly. */
    protected void fillWithStrangers(long groupId, int count) {
        for (int i = 0; i < count; i++) {
            Long userId = jdbc.queryForObject("INSERT INTO users (facebook_id, display_name, created_at, last_signed_in_at) "
                    + "VALUES (?, ?, now(), now()) RETURNING id", Long.class, "filler-" + java.util.UUID.randomUUID(), "Filler " + i);
            jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now(), false)", groupId, userId);
        }
    }
}
