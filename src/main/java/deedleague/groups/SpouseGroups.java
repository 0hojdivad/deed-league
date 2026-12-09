package deedleague.groups;

import deedleague.accounts.Users;
import deedleague.accounts.Users.User;
import deedleague.deeds.Couples;
import deedleague.friends.FriendshipEnded;
import deedleague.friends.Friendships;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spouse groups: proposals, the one-spouse-group-per-person rule, ending when the friendship ends,
 * and telling the deeds component who are a couple. Proposals lock both people's rows, lower ID
 * first, so two acceptances at the same moment cannot both pair one person.
 * Design: docs/intent/groups/groups-design.md § Spouse groups
 */
@Service
public class SpouseGroups implements Couples {

    /** The outcome of a proposal: a new pending proposal, or the spouse group made by proposing back. */
    record Proposed(Map<String, Object> proposal, Long groupId) {
    }

    private record Proposal(long id, long proposerId, long partnerId) {
    }

    private final JdbcTemplate jdbc;
    private final Users users;
    private final Friendships friendships;
    private final Groups groups;

    public SpouseGroups(JdbcTemplate jdbc, Users users, Friendships friendships, Groups groups) {
        this.jdbc = jdbc;
        this.users = users;
        this.friendships = friendships;
        this.groups = groups;
    }

    private void lockBoth(long a, long b) {
        jdbc.query("SELECT id FROM users WHERE id IN (?, ?) ORDER BY id FOR UPDATE", (rs, n) -> rs.getLong(1), a, b);
    }

    private boolean inSpouseGroup(long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM group_members WHERE user_id = ? AND spouse)",
                Boolean.class, userId));
    }

    private Map<String, Object> proposalView(long id, long other) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", id);
        p.put("with", users.find(other).orElseThrow());
        return p;
    }

    /** {@code incoming} and {@code outgoing} pending proposals, for {@code GET /api/groups}. */
    // @spec GRP-MAKE-007
    Map<String, List<Map<String, Object>>> proposals(long me) {
        Map<String, List<Map<String, Object>>> body = new LinkedHashMap<>();
        body.put("incoming", jdbc.query("SELECT id, proposer_id FROM spouse_proposals WHERE partner_id = ? AND status = 'pending' ORDER BY made_at, id",
                (rs, n) -> proposalView(rs.getLong("id"), rs.getLong("proposer_id")), me));
        body.put("outgoing", jdbc.query("SELECT id, partner_id FROM spouse_proposals WHERE proposer_id = ? AND status = 'pending' ORDER BY made_at, id",
                (rs, n) -> proposalView(rs.getLong("id"), rs.getLong("partner_id")), me));
        return body;
    }

    /**
     * Proposes a spouse group to a friend; proposing to someone who has already proposed accepts
     * their proposal instead. Refusals made after a write (cancelling a stale proposal) still commit.
     */
    // @spec GRP-SPOUSE-001, GRP-SPOUSE-002, GRP-SPOUSE-003
    @Transactional(noRollbackFor = GroupsProblem.class)
    public Proposed propose(long me, Object friendValue) {
        long friend = friendValue instanceof Number n ? n.longValue() : -1L;
        if (friend == me || !friendships.areFriends(me, friend)) {
            throw GroupsProblem.notFound("not_friends");
        }
        lockBoth(me, friend);
        List<Proposal> theirs = jdbc.query("SELECT id, proposer_id, partner_id FROM spouse_proposals "
                        + "WHERE proposer_id = ? AND partner_id = ? AND status = 'pending' FOR UPDATE",
                (rs, n) -> new Proposal(rs.getLong(1), rs.getLong(2), rs.getLong(3)), friend, me);
        if (!theirs.isEmpty()) {
            return new Proposed(null, acceptLocked(theirs.get(0)));
        }
        if (inSpouseGroup(me) || inSpouseGroup(friend)) {
            throw GroupsProblem.conflict("in_spouse_group");
        }
        boolean pending = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM spouse_proposals WHERE proposer_id = ? AND status = 'pending')", Boolean.class, me));
        if (pending) {
            throw GroupsProblem.conflict("proposal_pending");
        }
        long id = jdbc.queryForObject("INSERT INTO spouse_proposals (proposer_id, partner_id, status, made_at) VALUES (?, ?, 'pending', now()) RETURNING id",
                Long.class, me, friend);
        return new Proposed(proposalView(id, friend), null);
    }

    private Proposal pending(long id, String whose, long me) {
        return jdbc.query("SELECT id, proposer_id, partner_id FROM spouse_proposals WHERE id = ? AND " + whose + " = ? AND status = 'pending'",
                (rs, n) -> new Proposal(rs.getLong(1), rs.getLong(2), rs.getLong(3)), id, me)
                .stream().findFirst().orElseThrow(() -> GroupsProblem.notFound("no_such_proposal"));
    }

    private void close(long proposalId, String status) {
        jdbc.update("UPDATE spouse_proposals SET status = ?, answered_at = now() WHERE id = ? AND status = 'pending'", status, proposalId);
    }

    // @spec GRP-SPOUSE-004, GRP-SPOUSE-005, GRP-SPOUSE-006, GRP-SPOUSE-007, GRP-SPOUSE-013
    @Transactional(noRollbackFor = GroupsProblem.class)
    public long accept(long proposalId, long me) {
        Proposal p = pending(proposalId, "partner_id", me);
        lockBoth(p.proposerId(), p.partnerId());
        p = pending(proposalId, "partner_id", me);
        return acceptLocked(p);
    }

    /** With both people locked: checks the friendship and that neither is paired, then makes the group. */
    private long acceptLocked(Proposal p) {
        if (!friendships.areFriends(p.proposerId(), p.partnerId())) {
            close(p.id(), "cancelled");
            throw GroupsProblem.notFound("not_friends");
        }
        if (inSpouseGroup(p.proposerId()) || inSpouseGroup(p.partnerId())) {
            close(p.id(), "cancelled");
            throw GroupsProblem.conflict("in_spouse_group");
        }
        long groupId = jdbc.queryForObject("INSERT INTO groups (type, created_at) VALUES ('spouse', now()) RETURNING id", Long.class);
        jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now(), true), (?, ?, now(), true)",
                groupId, p.proposerId(), groupId, p.partnerId());
        close(p.id(), "accepted");
        jdbc.update("""
                UPDATE spouse_proposals SET status = 'cancelled', answered_at = now()
                WHERE status = 'pending' AND (proposer_id IN (?, ?) OR partner_id IN (?, ?))
                """, p.proposerId(), p.partnerId(), p.proposerId(), p.partnerId());
        return groupId;
    }

    // @spec GRP-SPOUSE-006
    @Transactional
    public void decline(long proposalId, long me) {
        close(pending(proposalId, "partner_id", me).id(), "declined");
    }

    // @spec GRP-SPOUSE-006
    @Transactional
    public void cancel(long proposalId, long me) {
        close(pending(proposalId, "proposer_id", me).id(), "cancelled");
    }

    /** {@code GET /api/spouse}: the person's spouse group and partner, or both null. */
    // @spec GRP-SPOUSE-011
    public Map<String, Object> spouse(long me) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("groupId", null);
        body.put("partner", null);
        jdbc.query("""
                SELECT m.group_id, o.user_id FROM group_members m JOIN group_members o ON o.group_id = m.group_id AND o.user_id <> m.user_id
                WHERE m.user_id = ? AND m.spouse
                """, rs -> {
            body.put("groupId", rs.getLong(1));
            body.put("partner", users.find(rs.getLong(2)).orElse((User) null));
        }, me);
        return body;
    }

    private List<Long> sharedSpouseGroups(long a, long b) {
        return jdbc.queryForList("""
                SELECT x.group_id FROM group_members x JOIN group_members y ON y.group_id = x.group_id
                WHERE x.spouse AND x.user_id = ? AND y.user_id = ?
                """, Long.class, a, b);
    }

    // @spec GRP-COUPLE-001
    @Override
    public boolean share(long a, long b) {
        return a != b && !sharedSpouseGroups(a, b).isEmpty();
    }

    /** In the transaction that ends a friendship: ends their spouse group and cancels proposals between them. */
    // @spec GRP-SPOUSE-009, GRP-SPOUSE-012, FRND-SHIP-007
    @EventListener
    public void friendshipEnded(FriendshipEnded e) {
        for (long groupId : sharedSpouseGroups(e.remover(), e.removed())) {
            groups.end(groupId);
        }
        jdbc.update("""
                UPDATE spouse_proposals SET status = 'cancelled', answered_at = now()
                WHERE status = 'pending' AND ((proposer_id = ? AND partner_id = ?) OR (proposer_id = ? AND partner_id = ?))
                """, e.remover(), e.removed(), e.removed(), e.remover());
    }
}
