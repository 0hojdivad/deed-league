package deedleague.groups;

import deedleague.accounts.Users;
import deedleague.accounts.Users.User;
import deedleague.friends.Friendships;
import deedleague.friends.Invitations;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Friends groups and the parts common to both group types: creating, viewing, renaming, leaving and
 * removing, invitations, suggestions, the group link and leaderboards.
 * Design: docs/intent/groups/groups-design.md
 */
@Service
public class Groups {

    static final int NAME_MAX = 40;
    static final int SUGGESTIONS = 20;

    private static final Pattern DAY = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final DateTimeFormatter STRICT_DAY = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    /** A group row. {@code name} and {@code ownerId} are null for a spouse group. */
    record Group(long id, String type, String name, Long ownerId) {
        boolean spouse() {
            return "spouse".equals(type);
        }
    }

    private final JdbcTemplate jdbc;
    private final Users users;
    private final Friendships friendships;
    private final Invitations invitations;
    private final Membership membership;

    public Groups(JdbcTemplate jdbc, Users users, Friendships friendships, Invitations invitations, Membership membership) {
        this.jdbc = jdbc;
        this.users = users;
        this.friendships = friendships;
        this.invitations = invitations;
        this.membership = membership;
    }

    // ------------------------------------------------------------------------------------------
    // Checks

    /** A group name: one line, trimmed, 1 to 40 characters (code points). */
    // @spec GRP-MAKE-002
    static String name(Object value) {
        if (!(value instanceof String s)) {
            throw new GroupsProblem(HttpStatus.BAD_REQUEST, "invalid_group");
        }
        String trimmed = s.strip();
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > NAME_MAX || trimmed.codePoints().anyMatch(Groups::isControl)) {
            throw new GroupsProblem(HttpStatus.BAD_REQUEST, "invalid_group");
        }
        return trimmed;
    }

    private static boolean isControl(int cp) {
        int type = Character.getType(cp);
        return Character.isISOControl(cp) || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }

    /** The first day of a leaderboard's range: a real date written YYYY-MM-DD, or null for all time. */
    // @spec GRP-BOARD-002, GRP-BOARD-003, DASH-API-002, DASH-API-003
    public static LocalDate from(String value) {
        if (value == null) {
            return null;
        }
        if (!DAY.matcher(value).matches()) {
            throw new GroupsProblem(HttpStatus.BAD_REQUEST, "invalid_range");
        }
        try {
            return LocalDate.parse(value, STRICT_DAY);
        } catch (DateTimeParseException e) {
            throw new GroupsProblem(HttpStatus.BAD_REQUEST, "invalid_range");
        }
    }

    /** The group, if {@code me} is a member; otherwise {@code no_such_group}, whether or not it exists. */
    // @spec GRP-MAKE-006
    Group memberOf(long groupId, long me, boolean lock) {
        return jdbc.query("SELECT g.id, g.type, g.name, g.owner_id FROM groups g "
                        + "JOIN group_members m ON m.group_id = g.id AND m.user_id = ? WHERE g.id = ?" + (lock ? " FOR UPDATE OF g" : ""),
                (rs, n) -> new Group(rs.getLong("id"), rs.getString("type"), rs.getString("name"),
                        rs.getObject("owner_id") == null ? null : rs.getLong("owner_id")), me, groupId)
                .stream().findFirst().orElseThrow(GroupsProblem::noSuchGroup);
    }

    /** A friends group of {@code me}'s; a spouse group is refused with {@code spouse_group}. */
    // @spec GRP-SPOUSE-010
    private Group friendsGroupOf(long groupId, long me) {
        Group g = memberOf(groupId, me, false);
        if (g.spouse()) {
            throw GroupsProblem.spouseGroup();
        }
        return g;
    }

    /** A friends group {@code me} owns. */
    // @spec GRP-MAKE-005
    private Group ownedBy(long groupId, long me) {
        Group g = friendsGroupOf(groupId, me);
        if (g.ownerId() != me) {
            throw GroupsProblem.notOwner();
        }
        return g;
    }

    // ------------------------------------------------------------------------------------------
    // Views

    private User user(long id) {
        return users.find(id).orElseThrow();
    }

    /** The group as {@code GET /api/groups/{id}} shows it. */
    // @spec GRP-MAKE-008
    Map<String, Object> detail(long groupId, long me) {
        Group g = memberOf(groupId, me, false);
        List<Map<String, Object>> members = jdbc.query("""
                SELECT u.id, u.display_name, u.picture_url, m.joined_at FROM group_members m JOIN users u ON u.id = m.user_id
                WHERE m.group_id = ? ORDER BY lower(u.display_name), u.id
                """, (rs, n) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("displayName", rs.getString("display_name"));
            m.put("pictureUrl", rs.getString("picture_url"));
            m.put("joinedAt", rs.getObject("joined_at", java.time.OffsetDateTime.class).toString());
            return m;
        }, groupId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", g.id());
        body.put("type", g.type());
        body.put("name", g.name());
        body.put("owner", g.ownerId() == null ? null : user(g.ownerId()));
        body.put("members", members);
        body.put("iAmOwner", g.ownerId() != null && g.ownerId() == me);
        return body;
    }

    /** {@code GET /api/groups}: groups, pending invitations and spouse proposals. */
    // @spec GRP-MAKE-007
    Map<String, Object> list(long me, Map<String, List<Map<String, Object>>> proposals) {
        List<Map<String, Object>> groups = jdbc.query("""
                SELECT g.id, g.type, g.name, g.owner_id,
                       (SELECT count(*) FROM group_members x WHERE x.group_id = g.id) AS member_count,
                       (SELECT x.user_id FROM group_members x WHERE x.group_id = g.id AND x.user_id <> ? AND g.type = 'spouse') AS partner_id
                FROM groups g JOIN group_members m ON m.group_id = g.id AND m.user_id = ?
                ORDER BY (g.type = 'spouse') DESC, lower(g.name), g.id
                """, (rs, n) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("id", rs.getLong("id"));
            g.put("type", rs.getString("type"));
            g.put("name", rs.getString("name"));
            long owner = rs.getLong("owner_id");
            g.put("owner", rs.wasNull() ? null : user(owner));
            g.put("memberCount", rs.getInt("member_count"));
            long partner = rs.getLong("partner_id");
            g.put("partner", rs.wasNull() ? null : user(partner));
            return g;
        }, me, me);
        List<Map<String, Object>> pending = jdbc.query("""
                SELECT i.id, i.inviter_id, g.id AS group_id, g.name FROM group_invitations i JOIN groups g ON g.id = i.group_id
                WHERE i.invited_id = ? AND i.status = 'pending' ORDER BY i.sent_at, i.id
                """, (rs, n) -> invitation(rs.getLong("id"), rs.getLong("group_id"), rs.getString("name"), rs.getLong("inviter_id")), me);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("groups", groups);
        body.put("invitations", pending);
        body.put("proposals", proposals);
        return body;
    }

    private Map<String, Object> invitation(long id, long groupId, String groupName, long inviterId) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("id", groupId);
        group.put("name", groupName);
        Map<String, Object> inv = new LinkedHashMap<>();
        inv.put("id", id);
        inv.put("group", group);
        inv.put("from", user(inviterId));
        return inv;
    }

    /** A friends group, as the dashboard lists it. */
    public record Summary(long id, String name, int memberCount) {
    }

    /** The person's friends groups, by name ignoring letter case and then by ID. */
    // @spec DASH-GRP-001
    public List<Summary> friendsGroupsOf(long me) {
        return jdbc.query("""
                SELECT g.id, g.name, (SELECT count(*) FROM group_members x WHERE x.group_id = g.id) AS member_count
                FROM groups g JOIN group_members m ON m.group_id = g.id AND m.user_id = ?
                WHERE g.type = 'friends'
                ORDER BY lower(g.name), g.id
                """, (rs, n) -> new Summary(rs.getLong("id"), rs.getString("name"), rs.getInt("member_count")), me);
    }

    // ------------------------------------------------------------------------------------------
    // Creating and running

    // @spec GRP-MAKE-001, GRP-MAKE-002, GRP-MAKE-003
    @Transactional
    public Map<String, Object> create(long me, Object nameValue) {
        String name = name(nameValue);
        membership.lockPerson(me);
        membership.checkRoomForAnotherGroup(me);
        long id = jdbc.queryForObject("INSERT INTO groups (type, name, owner_id, created_at) VALUES ('friends', ?, ?, now()) RETURNING id",
                Long.class, name, me);
        jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now(), false)", id, me);
        return detail(id, me);
    }

    // @spec GRP-MAKE-004, GRP-MAKE-005
    @Transactional
    public Map<String, Object> rename(long groupId, long me, Object nameValue) {
        ownedBy(groupId, me);
        String name = name(nameValue);
        jdbc.update("UPDATE groups SET name = ? WHERE id = ?", name, groupId);
        return detail(groupId, me);
    }

    /**
     * {@code DELETE /api/groups/{id}/members/{userId}}: leaving (one's own ID) or the owner removing a
     * member. A partner leaving ends a spouse group for both; the last member leaving deletes a
     * friends group; the owner leaving passes ownership to the earliest-joined member.
     */
    // @spec GRP-MEM-001, GRP-MEM-002, GRP-MEM-003, GRP-MEM-004, GRP-MEM-005, GRP-MAKE-005, GRP-SPOUSE-008
    @Transactional
    public void removeMember(long groupId, long me, long userId) {
        Group g = memberOf(groupId, me, true);
        if (userId != me) {
            if (g.spouse()) {
                if (!membership.isMember(groupId, userId)) {
                    throw GroupsProblem.notFound("no_such_member");
                }
                throw GroupsProblem.notOwner();
            }
            if (g.ownerId() != me) {
                throw GroupsProblem.notOwner();
            }
            if (!membership.isMember(groupId, userId)) {
                throw GroupsProblem.notFound("no_such_member");
            }
            jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", groupId, userId);
            jdbc.update("""
                    INSERT INTO group_removals (group_id, user_id, removed_at) VALUES (?, ?, now())
                    ON CONFLICT (group_id, user_id) DO UPDATE SET removed_at = EXCLUDED.removed_at
                    """, groupId, userId);
            return;
        }
        if (g.spouse()) {
            end(groupId);
            return;
        }
        jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", groupId, me);
        List<Long> next = jdbc.queryForList("SELECT user_id FROM group_members WHERE group_id = ? ORDER BY joined_at, user_id LIMIT 1",
                Long.class, groupId);
        if (next.isEmpty()) {
            end(groupId);
        } else if (g.ownerId() == me) {
            jdbc.update("UPDATE groups SET owner_id = ? WHERE id = ?", next.get(0), groupId);
        }
    }

    /** Deletes a group with everything that belongs to it, its link first. */
    // @spec GRP-MEM-005, GRP-LINK-009
    void end(long groupId) {
        invitations.endGroupLinks(groupId);
        jdbc.update("DELETE FROM groups WHERE id = ?", groupId);
    }

    // ------------------------------------------------------------------------------------------
    // Invitations

    /** An invitation result: whether it was made now, and the invitation. */
    record Invited(boolean created, Map<String, Object> invitation) {
    }

    // @spec GRP-INV-001, GRP-INV-002, GRP-INV-003, GRP-SPOUSE-010
    @Transactional
    public Invited invite(long groupId, long me, Object userIdValue) {
        Group g = friendsGroupOf(groupId, me);
        long userId = userIdValue instanceof Number n ? n.longValue() : -1L;
        if (userId == me || !friendships.areFriends(me, userId)) {
            throw GroupsProblem.notFound("not_friends");
        }
        if (membership.isMember(groupId, userId)) {
            throw GroupsProblem.conflict("already_member");
        }
        boolean declined = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM group_invitations WHERE group_id = ? AND invited_id = ? AND status = 'declined')",
                Boolean.class, groupId, userId));
        if (declined) {
            throw GroupsProblem.conflict("not_invitable");
        }
        List<Long> made = jdbc.queryForList("""
                INSERT INTO group_invitations (group_id, inviter_id, invited_id, status, sent_at) VALUES (?, ?, ?, 'pending', now())
                ON CONFLICT DO NOTHING RETURNING id
                """, Long.class, groupId, me, userId);
        if (!made.isEmpty()) {
            return new Invited(true, invitation(made.get(0), groupId, g.name(), me));
        }
        return jdbc.query("SELECT id, inviter_id FROM group_invitations WHERE group_id = ? AND invited_id = ? AND status = 'pending'",
                (rs, n) -> new Invited(false, invitation(rs.getLong("id"), groupId, g.name(), rs.getLong("inviter_id"))), groupId, userId).get(0);
    }

    private long pendingInvitationGroup(long invitationId, long me) {
        return jdbc.queryForList("SELECT group_id FROM group_invitations WHERE id = ? AND invited_id = ? AND status = 'pending'",
                Long.class, invitationId, me).stream().findFirst().orElseThrow(() -> GroupsProblem.notFound("no_such_invitation"));
    }

    /**
     * Joins the group; a refusal (full, too many groups) leaves the invitation pending. The invitation
     * stands whatever has become of its inviter: it invites the person to the group.
     */
    // @spec GRP-INV-004, GRP-INV-006, GRP-INV-008, GRP-INV-009
    @Transactional
    public Map<String, Object> accept(long invitationId, long me) {
        long groupId = pendingInvitationGroup(invitationId, me);
        membership.join(groupId, me);
        jdbc.update("UPDATE group_invitations SET status = 'accepted', answered_at = now() WHERE id = ?", invitationId);
        return detail(groupId, me);
    }

    // @spec GRP-INV-005, GRP-INV-006
    @Transactional
    public void decline(long invitationId, long me) {
        pendingInvitationGroup(invitationId, me);
        jdbc.update("UPDATE group_invitations SET status = 'declined', answered_at = now() WHERE id = ?", invitationId);
    }

    // ------------------------------------------------------------------------------------------
    // Suggestions

    /**
     * People to invite: not members, friends with at least two members, and friends of {@code me};
     * never someone invited, someone who refused, someone removed, or someone {@code me} dismissed.
     */
    // @spec GRP-SUGG-001, GRP-SUGG-002, GRP-SUGG-003
    public List<Map<String, Object>> suggestions(long groupId, long me) {
        friendsGroupOf(groupId, me);
        return jdbc.query("""
                WITH members AS (SELECT user_id AS id FROM group_members WHERE group_id = ?),
                counted AS (
                    SELECT CASE WHEN f.user_a = m.id THEN f.user_b ELSE f.user_a END AS id, count(DISTINCT m.id) AS n
                    FROM friendships f JOIN members m ON f.user_a = m.id OR f.user_b = m.id
                    GROUP BY 1)
                SELECT u.id, u.display_name, u.picture_url, c.n
                FROM counted c JOIN users u ON u.id = c.id
                WHERE c.n >= 2
                  AND c.id NOT IN (SELECT id FROM members)
                  AND EXISTS (SELECT 1 FROM friendships f WHERE f.user_a = least(?, c.id) AND f.user_b = greatest(?, c.id))
                  AND NOT EXISTS (SELECT 1 FROM group_invitations i
                                  WHERE i.group_id = ? AND i.invited_id = c.id AND i.status IN ('pending', 'declined'))
                  AND NOT EXISTS (SELECT 1 FROM group_removals r WHERE r.group_id = ? AND r.user_id = c.id)
                  AND NOT EXISTS (SELECT 1 FROM group_dismissed_suggestions d
                                  WHERE d.group_id = ? AND d.user_id = ? AND d.dismissed_id = c.id)
                ORDER BY c.n DESC, lower(u.display_name), u.id
                LIMIT
                """ + " " + SUGGESTIONS, (rs, n) -> {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", rs.getLong("id"));
            s.put("displayName", rs.getString("display_name"));
            s.put("pictureUrl", rs.getString("picture_url"));
            s.put("memberFriends", rs.getInt("n"));
            return s;
        }, groupId, me, me, groupId, groupId, groupId, me);
    }

    // @spec GRP-SUGG-004
    @Transactional
    public void dismiss(long groupId, long me, long userId) {
        friendsGroupOf(groupId, me);
        jdbc.update("""
                INSERT INTO group_dismissed_suggestions (group_id, user_id, dismissed_id, dismissed_at)
                SELECT ?, ?, id, now() FROM users WHERE id = ? ON CONFLICT DO NOTHING
                """, groupId, me, userId);
    }

    // ------------------------------------------------------------------------------------------
    // The group link

    // @spec GRP-LINK-001, GRP-MAKE-005
    public String link(long groupId, long me) {
        ownedBy(groupId, me);
        return invitations.groupLink(groupId, me);
    }

    // @spec GRP-LINK-002, GRP-MAKE-005
    public String resetLink(long groupId, long me) {
        ownedBy(groupId, me);
        return invitations.resetGroupLink(groupId, me);
    }

    // ------------------------------------------------------------------------------------------
    // Leaderboards

    /**
     * Every member with the points and number of the group's counted deeds they did: confirmed, with
     * another current member, not a couple's deed, and on or after {@code from} when given.
     */
    // @spec GRP-BOARD-001, GRP-BOARD-002, GRP-BOARD-004, GRP-BOARD-005, GRP-BOARD-006, GRP-COUPLE-002
    public List<Map<String, Object>> leaderboard(long groupId, long me, String fromValue) {
        friendsGroupOf(groupId, me);
        LocalDate from = from(fromValue);
        List<Map<String, Object>> rows = jdbc.query("""
                WITH members AS (SELECT user_id AS id FROM group_members WHERE group_id = ?),
                counted AS (
                    SELECT CASE WHEN d.creator_did_it THEN d.creator_id ELSE d.other_id END AS doer, d.points
                    FROM deeds d
                    WHERE d.status = 'confirmed' AND NOT d.couple_deed
                      AND d.creator_id IN (SELECT id FROM members) AND d.other_id IN (SELECT id FROM members)
                      AND (?::date IS NULL OR d.happened_on >= ?::date))
                SELECT u.id, u.display_name, u.picture_url, coalesce(sum(c.points), 0) AS points, count(c.doer) AS deeds
                FROM members m JOIN users u ON u.id = m.id LEFT JOIN counted c ON c.doer = m.id
                GROUP BY u.id, u.display_name, u.picture_url
                ORDER BY points DESC, lower(u.display_name), u.id
                """, (rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("member", new User(rs.getLong("id"), rs.getString("display_name"), rs.getString("picture_url")));
            row.put("points", rs.getInt("points"));
            row.put("deeds", rs.getInt("deeds"));
            return row;
        }, groupId, from, from);
        List<Map<String, Object>> ranked = new ArrayList<>();
        int rank = 0;
        Integer previous = null;
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            int points = (Integer) row.get("points");
            if (previous == null || points != previous) {
                rank = i + 1;
                previous = points;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("rank", rank);
            out.putAll(row);
            ranked.add(out);
        }
        return ranked;
    }
}
