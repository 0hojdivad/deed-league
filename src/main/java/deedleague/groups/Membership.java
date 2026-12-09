package deedleague.groups;

import deedleague.friends.GroupLinks;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Joining a friends group, by invitation or by link, under the limits on members and groups; and the
 * group-link view the friends component needs. Joins lock the person, then the group, so the limits
 * hold for joins at the same moment. Design: docs/intent/groups/groups-design.md
 */
@Component
public class Membership implements GroupLinks {

    static final int MAX_MEMBERS = 50;
    static final int MAX_GROUPS = 20;

    private final JdbcTemplate jdbc;

    public Membership(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LinkedGroup> group(long groupId) {
        return jdbc.query("SELECT id, name, owner_id FROM groups WHERE id = ? AND type = 'friends'",
                (rs, n) -> new LinkedGroup(rs.getLong("id"), rs.getString("name"), rs.getLong("owner_id")), groupId).stream().findFirst();
    }

    // @spec GRP-LINK-008, GRP-SUGG-002
    @Override
    public boolean removed(long groupId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM group_removals WHERE group_id = ? AND user_id = ?)", Boolean.class, groupId, userId));
    }

    boolean isMember(long groupId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ?)", Boolean.class, groupId, userId));
    }

    /** Locks the person's row, so their group count cannot change underneath a join or a new group. */
    void lockPerson(long userId) {
        jdbc.query("SELECT id FROM users WHERE id = ? FOR UPDATE", (rs, n) -> rs.getLong(1), userId);
    }

    /** Refuses with {@code too_many_groups} if the person is already in 20 friends groups. Lock the person first. */
    // @spec GRP-MAKE-003
    void checkRoomForAnotherGroup(long userId) {
        Integer groups = jdbc.queryForObject("""
                SELECT count(*) FROM group_members m JOIN groups g ON g.id = m.group_id
                WHERE m.user_id = ? AND g.type = 'friends'
                """, Integer.class, userId);
        if (groups >= MAX_GROUPS) {
            throw GroupsProblem.conflict("too_many_groups");
        }
    }

    /**
     * Adds the person to a friends group: refuses a member ({@code already_member}), someone in 20
     * friends groups ({@code too_many_groups}, checked first) and a full group ({@code group_full}).
     * Joining cancels their pending invitations to the group, forgets their earlier refusals (so they
     * can be invited and suggested again) and forgets a removal.
     */
    // @spec GRP-MAKE-003, GRP-MAKE-009, GRP-MAKE-010, GRP-INV-007, GRP-MEM-006, GRP-INV-002, GRP-SUGG-002
    @Override
    public void join(long groupId, long userId) {
        lockPerson(userId);
        String type = jdbc.query("SELECT type FROM groups WHERE id = ? FOR UPDATE", (rs, n) -> rs.getString(1), groupId)
                .stream().findFirst().orElseThrow(GroupsProblem::noSuchGroup);
        if (!"friends".equals(type)) {
            throw GroupsProblem.spouseGroup();
        }
        if (isMember(groupId, userId)) {
            throw GroupsProblem.conflict("already_member");
        }
        checkRoomForAnotherGroup(userId);
        Integer members = jdbc.queryForObject("SELECT count(*) FROM group_members WHERE group_id = ?", Integer.class, groupId);
        if (members >= MAX_MEMBERS) {
            throw GroupsProblem.conflict("group_full");
        }
        jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now(), false)", groupId, userId);
        jdbc.update("UPDATE group_invitations SET status = 'cancelled', answered_at = now() WHERE group_id = ? AND invited_id = ? AND status = 'pending'",
                groupId, userId);
        // An earlier refusal says nothing once the person has joined.
        jdbc.update("DELETE FROM group_invitations WHERE group_id = ? AND invited_id = ? AND status = 'declined'", groupId, userId);
        jdbc.update("DELETE FROM group_removals WHERE group_id = ? AND user_id = ?", groupId, userId);
    }
}
