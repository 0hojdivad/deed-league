package deedleague.deeds;

import deedleague.accounts.Users.User;
import deedleague.friends.DeedInvitationExpired;
import deedleague.friends.DeedInvitations;
import deedleague.friends.FriendshipEnded;
import deedleague.friends.Friendships;
import deedleague.friends.InvitedDeeds;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Deeds: recording them, the agreement between their two people, removal by agreement, deeds with
 * someone not yet on DeedLeague, and balances. Every action is one conditional update, so it applies
 * only to the deed as its person saw it, and two simultaneous actions cannot both apply.
 * Design: docs/intent/deeds/deeds-design.md
 */
@Service
public class Deeds implements InvitedDeeds {

    static final int MAX_CHANGES = 3;
    static final int MAX_PENDING = 20;
    static final int HISTORY = 100;

    /** A deed row. {@code otherId} and {@code waitingOn} may be null (an invitee). */
    record Row(long id, long creatorId, Long otherId, String inviteeName, boolean creatorDidIt, String description, int points,
               LocalDate happenedOn, String status, Long waitingOn, int changes, Long removalAskedBy,
               String creatorName, String creatorPicture, String otherName, String otherPicture) {

        boolean involves(long userId) {
            return creatorId == userId || (otherId != null && otherId == userId);
        }
    }

    private static final String SELECT = """
            SELECT d.*, c.display_name AS creator_name, c.picture_url AS creator_picture,
                   o.display_name AS other_name, o.picture_url AS other_picture
            FROM deeds d JOIN users c ON c.id = d.creator_id LEFT JOIN users o ON o.id = d.other_id
            """;

    private final JdbcTemplate jdbc;
    private final Friendships friendships;
    private final DeedInvitations invitations;
    private final Couples couples;

    public Deeds(JdbcTemplate jdbc, Friendships friendships, @Lazy DeedInvitations invitations, @Lazy Couples couples) {
        this.jdbc = jdbc;
        this.friendships = friendships;
        this.invitations = invitations;
        this.couples = couples;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("creator_id"), nullableLong(rs, "other_id"), rs.getString("invitee_name"),
                rs.getBoolean("creator_did_it"), rs.getString("description"), rs.getInt("points"),
                rs.getObject("happened_on", LocalDate.class), rs.getString("status"), nullableLong(rs, "waiting_on"),
                rs.getInt("changes"), nullableLong(rs, "removal_asked_by"),
                rs.getString("creator_name"), rs.getString("creator_picture"), rs.getString("other_name"), rs.getString("other_picture"));
    }

    private Optional<Row> find(long id) {
        return jdbc.query(SELECT + " WHERE d.id = ?", Deeds::row, id).stream().findFirst();
    }

    /** The deed, if {@code userId} is one of its two people. */
    private Row mine(long id, long userId) {
        return find(id).filter(r -> r.involves(userId)).orElseThrow(DeedsProblem::noSuchDeed);
    }

    // ------------------------------------------------------------------------------------------
    // Recording

    /** Records a pending deed waiting on the other person; with an invitee, also makes its invitation. */
    // @spec DEED-REC-001, DEED-REC-002, DEED-REC-007, DEED-REC-009, DEED-INV-001
    @Transactional
    public Map<String, Object> record(long me, DeedInput in) {
        if (in.friendId() != null) {
            if (!friendships.areFriends(me, in.friendId())) {
                throw new DeedsProblem(HttpStatus.NOT_FOUND, "not_friends", null);
            }
            long pending = jdbc.queryForObject(
                    "SELECT count(*) FROM deeds WHERE creator_id = ? AND other_id = ? AND status = 'pending' AND waiting_on = ?",
                    Long.class, me, in.friendId(), in.friendId());
            if (pending >= MAX_PENDING) {
                throw tooMany();
            }
        } else {
            long pending = jdbc.queryForObject(
                    "SELECT count(*) FROM deeds WHERE creator_id = ? AND other_id IS NULL AND status = 'pending' AND invitee_name = ?",
                    Long.class, me, in.inviteeName());
            if (pending >= MAX_PENDING) {
                throw tooMany();
            }
        }
        long id = jdbc.queryForObject("""
                INSERT INTO deeds (creator_id, other_id, invitee_name, creator_did_it, description, points, happened_on,
                                   status, waiting_on, created_at, changed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'pending', ?, now(), now()) RETURNING id
                """, Long.class, me, in.friendId(), in.inviteeName(), in.iDidIt(), in.description(), in.points(),
                in.happenedOn(), in.friendId());
        if (in.inviteeName() != null) {
            invitations.invite(id, me);
        }
        return view(find(id).orElseThrow(), me);
    }

    private static DeedsProblem tooMany() {
        return new DeedsProblem(HttpStatus.TOO_MANY_REQUESTS, "too_many_pending", null);
    }

    // ------------------------------------------------------------------------------------------
    // Agreeing

    /** Applies a conditional update for {@code me}; nothing changed means 404 (not theirs) or 409. */
    private Map<String, Object> apply(long id, long me, String set, String condition, Object... extra) {
        Object[] args = new Object[extra.length + 1];
        System.arraycopy(extra, 0, args, 0, extra.length);
        args[extra.length] = id;
        int changed = jdbc.update("UPDATE deeds SET " + set + ", changed_at = now() WHERE " + condition + " AND id = ?", args);
        Row row = mine(id, me);
        if (changed == 0) {
            throw DeedsProblem.changed();
        }
        return view(row, me);
    }

    /** Confirms, recording whether the two share a spouse group at this moment (a couple's deed). */
    // @spec DEED-FLOW-001, DEED-FLOW-006, DEED-FLOW-007, DEED-FLOW-008, DEED-FLOW-009, DEED-FLOW-010
    @Transactional
    public Map<String, Object> confirm(long id, long me) {
        boolean couple = find(id).filter(r -> r.otherId() != null).map(r -> couples.share(r.creatorId(), r.otherId())).orElse(false);
        return apply(id, me, "status = 'confirmed', waiting_on = NULL, decided_at = now(), couple_deed = ?",
                "status = 'pending' AND waiting_on = ?", couple, me);
    }

    // @spec DEED-FLOW-002, DEED-FLOW-006, DEED-FLOW-007, DEED-FLOW-009
    @Transactional
    public Map<String, Object> decline(long id, long me) {
        return apply(id, me, "status = 'declined', waiting_on = NULL, decided_at = now()",
                "status = 'pending' AND waiting_on = ?", me);
    }

    // @spec DEED-FLOW-003, DEED-FLOW-004, DEED-FLOW-006, DEED-FLOW-007, DEED-FLOW-009
    @Transactional
    public Map<String, Object> changePoints(long id, long me, int points) {
        return apply(id, me,
                "points = ?, changes = changes + 1, waiting_on = CASE WHEN waiting_on = creator_id THEN other_id ELSE creator_id END",
                "status = 'pending' AND waiting_on = ? AND changes < " + MAX_CHANGES + " AND points <> ?", points, me, points);
    }

    /**
     * Withdraws a deed waiting on its other person or invitee. Its invitation is ended first, in the
     * same order of locking as accepting an invitation, so the two never interleave.
     */
    // @spec DEED-FLOW-005, DEED-FLOW-006, DEED-FLOW-007, DEED-FLOW-009, DEED-INV-004, DEED-INV-007
    @Transactional
    public Map<String, Object> withdraw(long id, long me) {
        invitations.cancel(id);
        return apply(id, me, "status = 'withdrawn', waiting_on = NULL, decided_at = now()",
                "status = 'pending' AND creator_id = ? AND waiting_on IS DISTINCT FROM creator_id", me);
    }

    // ------------------------------------------------------------------------------------------
    // Removing a confirmed deed

    private static final String FRIENDS = """
            EXISTS (SELECT 1 FROM friendships f
                    WHERE f.user_a = least(deeds.creator_id, deeds.other_id) AND f.user_b = greatest(deeds.creator_id, deeds.other_id))
            """;

    // @spec DEED-RM-001, DEED-RM-005, DEED-FLOW-007
    @Transactional
    public Map<String, Object> askRemoval(long id, long me) {
        return apply(id, me, "removal_asked_by = ?",
                "status = 'confirmed' AND removal_asked_by IS NULL AND (creator_id = ? OR other_id = ?) AND " + FRIENDS, me, me, me);
    }

    // @spec DEED-RM-002, DEED-RM-005, DEED-FLOW-007
    @Transactional
    public Map<String, Object> agreeRemoval(long id, long me) {
        return apply(id, me, "status = 'removed', removal_asked_by = NULL, removed_at = now()",
                "status = 'confirmed' AND removal_asked_by IS NOT NULL AND removal_asked_by <> ? AND (creator_id = ? OR other_id = ?)", me, me, me);
    }

    // @spec DEED-RM-003, DEED-RM-005, DEED-FLOW-007
    @Transactional
    public Map<String, Object> refuseRemoval(long id, long me) {
        return apply(id, me, "removal_asked_by = NULL",
                "status = 'confirmed' AND removal_asked_by IS NOT NULL AND removal_asked_by <> ? AND (creator_id = ? OR other_id = ?)", me, me, me);
    }

    // @spec DEED-RM-004, DEED-RM-005, DEED-FLOW-007
    @Transactional
    public Map<String, Object> cancelRemoval(long id, long me) {
        return apply(id, me, "removal_asked_by = NULL", "status = 'confirmed' AND removal_asked_by = ?", me);
    }

    // ------------------------------------------------------------------------------------------
    // Deeds with an invitee: what the friends component sees

    /** The deed's summary, only while it is pending and waits on its invitee. */
    // @spec DEED-INV-006
    @Override
    public Optional<Summary> summary(long deedId) {
        return jdbc.query("SELECT creator_did_it, points, description FROM deeds WHERE id = ? AND status = 'pending' AND other_id IS NULL",
                (rs, n) -> new Summary(rs.getBoolean("creator_did_it"), rs.getInt("points"), rs.getString("description")),
                deedId).stream().findFirst();
    }

    /** Makes the person who accepted the invitation the deed's other person, waiting on them. */
    // @spec DEED-INV-003
    @Override
    public void handOver(long deedId, long userId) {
        int done = jdbc.update("""
                UPDATE deeds SET other_id = ?, waiting_on = ?, invitee_name = NULL, changed_at = now()
                WHERE id = ? AND status = 'pending' AND other_id IS NULL AND creator_id <> ?
                """, userId, userId, deedId, userId);
        if (done == 0) {
            throw new IllegalStateException("deed " + deedId + " can no longer be handed over");
        }
    }

    /** An invitation that expired unanswered withdraws its deed. */
    // @spec DEED-INV-005
    @EventListener
    public void invitationExpired(DeedInvitationExpired e) {
        jdbc.update("""
                UPDATE deeds SET status = 'withdrawn', waiting_on = NULL, decided_at = now(), changed_at = now()
                WHERE id = ? AND status = 'pending' AND other_id IS NULL
                """, e.deedId());
    }

    /** When a friendship ends: pending deeds between the two are withdrawn and removal requests closed. */
    // @spec DEED-FRND-001, DEED-FRND-002
    @EventListener
    public void friendshipEnded(FriendshipEnded e) {
        String pair = "((creator_id = ? AND other_id = ?) OR (creator_id = ? AND other_id = ?))";
        jdbc.update("UPDATE deeds SET status = 'withdrawn', waiting_on = NULL, decided_at = now(), changed_at = now() "
                + "WHERE status = 'pending' AND " + pair, e.remover(), e.removed(), e.removed(), e.remover());
        jdbc.update("UPDATE deeds SET removal_asked_by = NULL, changed_at = now() "
                + "WHERE status = 'confirmed' AND removal_asked_by IS NOT NULL AND " + pair, e.remover(), e.removed(), e.removed(), e.remover());
    }

    // ------------------------------------------------------------------------------------------
    // Listing and balances

    /** The person's deeds in three lists, each deed seen from their side. */
    // @spec DEED-LIST-001, DEED-LIST-002
    public Map<String, List<Map<String, Object>>> list(long me) {
        String mine = " WHERE (d.creator_id = ? OR d.other_id = ?) ";
        // Null-safe comparisons throughout, so each condition is true or false, never null.
        String waitingOnMe = "((d.status = 'pending' AND d.waiting_on IS NOT DISTINCT FROM ?) "
                + "OR (d.status = 'confirmed' AND d.removal_asked_by IS NOT NULL AND d.removal_asked_by IS DISTINCT FROM ?))";
        String waitingOnThem = "((d.status = 'pending' AND d.waiting_on IS DISTINCT FROM ?) "
                + "OR (d.status = 'confirmed' AND d.removal_asked_by IS NOT DISTINCT FROM ?))";
        String order = " ORDER BY d.changed_at DESC, d.id DESC";
        Map<String, List<Map<String, Object>>> lists = new LinkedHashMap<>();
        lists.put("waitingOnMe", views(jdbc.query(SELECT + mine + "AND " + waitingOnMe + order, Deeds::row, me, me, me, me), me));
        lists.put("waitingOnThem", views(jdbc.query(SELECT + mine + "AND " + waitingOnThem + order, Deeds::row, me, me, me, me), me));
        lists.put("history", views(jdbc.query(SELECT + mine + "AND NOT " + waitingOnMe + " AND NOT " + waitingOnThem + order + " LIMIT " + HISTORY,
                Deeds::row, me, me, me, me, me, me), me));
        return lists;
    }

    private List<Map<String, Object>> views(List<Row> rows, long me) {
        return rows.stream().map(r -> view(r, me)).toList();
    }

    /** A deed as the API shows it to {@code me}. */
    // @spec DEED-INV-002, DEED-LIST-003
    Map<String, Object> view(Row r, long me) {
        boolean iCreated = r.creatorId() == me;
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.id());
        if (iCreated) {
            v.put("with", r.otherId() == null ? null : new User(r.otherId(), r.otherName(), r.otherPicture()));
        } else {
            v.put("with", new User(r.creatorId(), r.creatorName(), r.creatorPicture()));
        }
        boolean invitee = iCreated && r.otherId() == null;
        v.put("inviteeName", invitee ? r.inviteeName() : null);
        v.put("iDidIt", iCreated == r.creatorDidIt());
        v.put("description", r.description());
        v.put("points", r.points());
        v.put("happenedOn", r.happenedOn().toString());
        v.put("status", r.status());
        v.put("waitingOnMe", "pending".equals(r.status()) && r.waitingOn() != null && r.waitingOn() == me);
        v.put("changes", r.changes());
        v.put("iCreatedIt", iCreated);
        v.put("removalAskedBy", r.removalAskedBy() == null ? null : r.removalAskedBy() == me ? "me" : "them");
        v.put("inviteLink", invitee && "pending".equals(r.status()) ? invitations.link(r.id()).orElse(null) : null);
        return v;
    }

    /** One entry per friend: points each did for the other in confirmed deeds, over all time. */
    // @spec DEED-BAL-001, DEED-FRND-003, DEED-RM-006
    public List<Map<String, Object>> balances(long me) {
        return friendships.friendsOf(me).stream().map(friend -> {
            Map<String, Object> totals = jdbc.queryForMap("""
                    SELECT coalesce(sum(points) FILTER (WHERE (creator_id = ? AND creator_did_it) OR (other_id = ? AND NOT creator_did_it)), 0) AS mine,
                           coalesce(sum(points) FILTER (WHERE (creator_id = ? AND creator_did_it) OR (other_id = ? AND NOT creator_did_it)), 0) AS theirs
                    FROM deeds
                    WHERE status = 'confirmed' AND ((creator_id = ? AND other_id = ?) OR (creator_id = ? AND other_id = ?))
                    """, me, me, friend.id(), friend.id(), me, friend.id(), friend.id(), me);
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("friend", friend);
            b.put("mine", ((Number) totals.get("mine")).intValue());
            b.put("theirs", ((Number) totals.get("theirs")).intValue());
            return b;
        }).toList();
    }
}
