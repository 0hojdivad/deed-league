package deedleague.friends;

import deedleague.accounts.Users;
import deedleague.accounts.Users.User;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Personal links, deed invitations and group links: making them, finding a working one from its
 * token, and accepting it. Design: docs/intent/friends/friends-design.md § Invite links and
 * invitations; group links: docs/intent/groups/groups-design.md § The invite link
 */
@Service
public class Invitations {

    /** A working invitation. {@code deedId} is set only for a deed invitation, {@code groupId} for a group link. */
    public record Invitation(long id, long inviterId, String kind, Long deedId, Long groupId) {
        boolean isDeed() {
            return "deed".equals(kind);
        }

        boolean isGroup() {
            return "group".equals(kind);
        }
    }

    /**
     * What the invitation page shows. The deed's description is null unless it may be shown;
     * {@code group} is set only for a group link.
     */
    public record Description(User inviter, String kind, InvitationMessages.Message message, InvitedDeeds.Summary deed,
                              GroupLinks.LinkedGroup group) {
    }

    /** The outcome of accepting: the inviter, and the group joined for a group link. */
    public record Accepted(User inviter, GroupLinks.LinkedGroup group) {
    }

    /** A working invitation: not ended, and for a deed invitation not used and not yet expired. */
    private static final String WORKING = """
            SELECT id, inviter_id, kind, deed_id, group_id FROM invitations
            WHERE token_hash = ? AND ended_at IS NULL
              AND (kind IN ('personal', 'group') OR (used_at IS NULL AND expires_at > now()))
            """;

    private final JdbcTemplate jdbc;
    private final LinkTokens tokens;
    private final Friendships friendships;
    private final Users users;
    private final InvitedDeeds deeds;
    private final InvitationMessages messages;
    private final GroupLinks groups;

    public Invitations(JdbcTemplate jdbc, LinkTokens tokens, Friendships friendships, Users users, InvitedDeeds deeds,
                       InvitationMessages messages, GroupLinks groups) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.friendships = friendships;
        this.users = users;
        this.deeds = deeds;
        this.messages = messages;
        this.groups = groups;
    }

    /** The token of the person's working personal link, making one if they have none. */
    // @spec FRND-LINK-001, FRND-LINK-004
    @Transactional
    public String personalLink(long userId) {
        Optional<String> existing = workingPersonalToken(userId);
        if (existing.isPresent()) {
            return existing.get();
        }
        // The partial unique index allows one working personal link; a simultaneous request wins or waits.
        long id = nextId();
        byte[] salt = tokens.newSalt();
        int made = jdbc.update("""
                INSERT INTO invitations (id, token_hash, salt, inviter_id, kind, created_at)
                OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, 'personal', now())
                ON CONFLICT DO NOTHING
                """, id, LinkTokens.hash(tokens.token(id, salt)), salt, userId);
        return made == 1 ? tokens.token(id, salt) : workingPersonalToken(userId).orElseThrow();
    }

    private Optional<String> workingPersonalToken(long userId) {
        return jdbc.query("SELECT id, salt FROM invitations WHERE inviter_id = ? AND kind = 'personal' AND ended_at IS NULL",
                (rs, n) -> tokens.token(rs.getLong("id"), rs.getBytes("salt")), userId).stream().findFirst();
    }

    /** Ends the person's personal link and makes a new one. */
    // @spec FRND-LINK-005
    @Transactional
    public String resetPersonalLink(long userId) {
        jdbc.update("UPDATE invitations SET ended_at = now() WHERE inviter_id = ? AND kind = 'personal' AND ended_at IS NULL", userId);
        return personalLink(userId);
    }

    /** Makes a deed invitation, working for 30 days, and returns its token. */
    // @spec FRND-DINV-001
    public String deedInvitation(long deedId, long inviterId) {
        long id = nextId();
        byte[] salt = tokens.newSalt();
        String token = tokens.token(id, salt);
        jdbc.update("""
                INSERT INTO invitations (id, token_hash, salt, inviter_id, kind, deed_id, created_at, expires_at)
                OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, 'deed', ?, now(), now() + interval '30 days')
                """, id, LinkTokens.hash(token), salt, inviterId, deedId);
        return token;
    }

    /** Cancels every working invitation carrying the deed. */
    // @spec FRND-DINV-003
    public void cancelDeedInvitations(long deedId) {
        jdbc.update("UPDATE invitations SET ended_at = now() WHERE kind = 'deed' AND deed_id = ? AND ended_at IS NULL", deedId);
    }

    /** The token of the deed's working deed invitation, if it has one. */
    // @spec FRND-DINV-005
    public Optional<String> deedInvitationToken(long deedId) {
        return jdbc.query("""
                SELECT id, salt FROM invitations
                WHERE kind = 'deed' AND deed_id = ? AND ended_at IS NULL AND used_at IS NULL AND expires_at > now()
                """, (rs, n) -> tokens.token(rs.getLong("id"), rs.getBytes("salt")), deedId).stream().findFirst();
    }

    /** The token of the group's working link, making one (with {@code ownerId} as inviter) if it has none. */
    // @spec GRP-LINK-001
    @Transactional
    public String groupLink(long groupId, long ownerId) {
        Optional<String> existing = workingGroupToken(groupId);
        if (existing.isPresent()) {
            return existing.get();
        }
        long id = nextId();
        byte[] salt = tokens.newSalt();
        int made = jdbc.update("""
                INSERT INTO invitations (id, token_hash, salt, inviter_id, kind, group_id, created_at)
                OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, 'group', ?, now())
                ON CONFLICT DO NOTHING
                """, id, LinkTokens.hash(tokens.token(id, salt)), salt, ownerId, groupId);
        return made == 1 ? tokens.token(id, salt) : workingGroupToken(groupId).orElseThrow();
    }

    private Optional<String> workingGroupToken(long groupId) {
        return jdbc.query("SELECT id, salt FROM invitations WHERE group_id = ? AND kind = 'group' AND ended_at IS NULL",
                (rs, n) -> tokens.token(rs.getLong("id"), rs.getBytes("salt")), groupId).stream().findFirst();
    }

    /** Ends the group's link and makes a new one. */
    // @spec GRP-LINK-002
    @Transactional
    public String resetGroupLink(long groupId, long ownerId) {
        endGroupLinks(groupId);
        return groupLink(groupId, ownerId);
    }

    /** Stops the group's link working, as when the group is deleted. */
    // @spec GRP-LINK-009
    public void endGroupLinks(long groupId) {
        jdbc.update("UPDATE invitations SET ended_at = now() WHERE kind = 'group' AND group_id = ? AND ended_at IS NULL", groupId);
    }

    private long nextId() {
        return jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('invitations', 'id'))", Long.class);
    }

    private Optional<Invitation> working(String token, boolean lock) {
        if (!LinkTokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.query(WORKING + (lock ? " FOR UPDATE" : ""),
                (rs, n) -> new Invitation(rs.getLong("id"), rs.getLong("inviter_id"), rs.getString("kind"),
                        rs.getObject("deed_id") == null ? null : rs.getLong("deed_id"),
                        rs.getObject("group_id") == null ? null : rs.getLong("group_id")),
                (Object) LinkTokens.hash(token)).stream().findFirst();
    }

    /**
     * What the page shows about a working invitation, for {@code viewer} (null when not signed in).
     * The deed's description is included only for a signed-in viewer who is not the inviter.
     */
    // @spec FRND-INV-002, FRND-INV-003, FRND-INV-004, FRND-INV-005, GRP-LINK-003, GRP-LINK-004, GRP-LINK-008
    public Description describe(String token, Long viewer) {
        Invitation inv = working(token, false).orElseThrow(FriendsProblem::gone);
        if (inv.isGroup()) {
            GroupLinks.LinkedGroup group = linkedGroup(inv);
            if (group == null) {
                throw FriendsProblem.gone();
            }
            if (viewer != null && groups.removed(group.id(), viewer)) {
                throw FriendsProblem.gone();
            }
            User owner = users.find(group.ownerId()).orElseThrow(FriendsProblem::gone);
            return new Description(owner, inv.kind(), messages.group(owner.displayName(), group.name()), null, group);
        }
        User inviter = users.find(inv.inviterId()).orElseThrow(FriendsProblem::gone);
        if (!inv.isDeed()) {
            return new Description(inviter, inv.kind(), messages.personal(inviter.displayName()), null, null);
        }
        InvitedDeeds.Summary deed = deeds.summary(inv.deedId()).orElseThrow(FriendsProblem::gone);
        boolean showDescription = viewer != null && viewer != inv.inviterId();
        return new Description(inviter, inv.kind(), messages.deed(inviter.displayName(), deed),
                showDescription ? deed : new InvitedDeeds.Summary(deed.inviterDidIt(), deed.points(), null), null);
    }

    private GroupLinks.LinkedGroup linkedGroup(Invitation inv) {
        return inv.groupId() == null ? null : groups.group(inv.groupId()).orElse(null);
    }

    /**
     * Accepts a working invitation: the two become friends, and a deed invitation hands its deed
     * over and stops working. The row lock makes simultaneous acceptances of one deed invitation
     * queue; all but the first then find it used.
     */
    // @spec FRND-INV-005, FRND-INV-006, FRND-INV-007, FRND-INV-008, FRND-INV-009, FRND-INV-010, FRND-INV-011
    // @spec FRND-DINV-002, FRND-DINV-004, GRP-LINK-005, GRP-LINK-006, GRP-LINK-007, GRP-LINK-008
    @Transactional
    public Accepted accept(String token, long me) {
        Invitation inv = working(token, true).orElseThrow(FriendsProblem::gone);
        if (inv.isGroup()) {
            return acceptGroupLink(inv, me);
        }
        if (inv.inviterId() == me) {
            throw new FriendsProblem(HttpStatus.CONFLICT, "own_invitation");
        }
        User inviter = users.find(inv.inviterId()).orElseThrow(FriendsProblem::gone);
        if (!inv.isDeed()) {
            if (friendships.removed(inv.inviterId(), me)) {
                throw FriendsProblem.gone();
            }
            if (friendships.areFriends(inv.inviterId(), me)) {
                throw new FriendsProblem(HttpStatus.CONFLICT, "already_friends");
            }
            friendships.befriend(inv.inviterId(), me);
            return new Accepted(inviter, null);
        }
        if (deeds.summary(inv.deedId()).isEmpty()) {
            throw FriendsProblem.gone();
        }
        jdbc.update("UPDATE invitations SET used_by = ?, used_at = now() WHERE id = ?", me, inv.id());
        friendships.befriend(inv.inviterId(), me);
        deeds.handOver(inv.deedId(), me);
        return new Accepted(inviter, null);
    }

    /**
     * Joins the group, and makes the visitor the current owner's friend unless that owner removed
     * them as a friend. A person removed from the group finds the link gone.
     */
    private Accepted acceptGroupLink(Invitation inv, long me) {
        GroupLinks.LinkedGroup group = linkedGroup(inv);
        if (group == null || groups.removed(group.id(), me)) {
            throw FriendsProblem.gone();
        }
        groups.join(group.id(), me);
        User owner = users.find(group.ownerId()).orElseThrow(FriendsProblem::gone);
        if (owner.id() != me && !friendships.areFriends(owner.id(), me) && !friendships.removed(owner.id(), me)) {
            friendships.befriend(owner.id(), me);
        }
        return new Accepted(owner, group);
    }

    /** The inviter of a working invitation, for the link preview; empty if the link does not work. */
    public Optional<Description> preview(String token) {
        try {
            return Optional.of(describe(token, null));
        } catch (FriendsProblem e) {
            return Optional.empty();
        }
    }
}
