package deedleague.friends;

import deedleague.accounts.Users;
import deedleague.accounts.Users.User;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Personal links and deed invitations: making them, finding a working one from its token, and
 * accepting it. Design: docs/intent/friends/friends-design.md § Invite links and invitations
 */
@Service
public class Invitations {

    /** A working invitation. {@code deedId} is null for a personal link. */
    public record Invitation(long id, long inviterId, String kind, Long deedId) {
        boolean isDeed() {
            return "deed".equals(kind);
        }
    }

    /** What the invitation page shows. The deed's description is null unless it may be shown. */
    public record Description(User inviter, String kind, InvitationMessages.Message message, InvitedDeeds.Summary deed) {
    }

    /** A working invitation: not ended, and for a deed invitation not used and not yet expired. */
    private static final String WORKING = """
            SELECT id, inviter_id, kind, deed_id FROM invitations
            WHERE token_hash = ? AND ended_at IS NULL
              AND (kind = 'personal' OR (used_at IS NULL AND expires_at > now()))
            """;

    private final JdbcTemplate jdbc;
    private final LinkTokens tokens;
    private final Friendships friendships;
    private final Users users;
    private final InvitedDeeds deeds;
    private final InvitationMessages messages;

    public Invitations(JdbcTemplate jdbc, LinkTokens tokens, Friendships friendships, Users users, InvitedDeeds deeds,
                       InvitationMessages messages) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.friendships = friendships;
        this.users = users;
        this.deeds = deeds;
        this.messages = messages;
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

    private long nextId() {
        return jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('invitations', 'id'))", Long.class);
    }

    private Optional<Invitation> working(String token, boolean lock) {
        if (!LinkTokens.wellFormed(token)) {
            return Optional.empty();
        }
        return jdbc.query(WORKING + (lock ? " FOR UPDATE" : ""),
                (rs, n) -> new Invitation(rs.getLong("id"), rs.getLong("inviter_id"), rs.getString("kind"),
                        rs.getObject("deed_id") == null ? null : rs.getLong("deed_id")),
                (Object) LinkTokens.hash(token)).stream().findFirst();
    }

    /**
     * What the page shows about a working invitation, for {@code viewer} (null when not signed in).
     * The deed's description is included only for a signed-in viewer who is not the inviter.
     */
    // @spec FRND-INV-002, FRND-INV-003, FRND-INV-004, FRND-INV-005
    public Description describe(String token, Long viewer) {
        Invitation inv = working(token, false).orElseThrow(FriendsProblem::gone);
        User inviter = users.find(inv.inviterId()).orElseThrow(FriendsProblem::gone);
        if (!inv.isDeed()) {
            return new Description(inviter, inv.kind(), messages.personal(inviter.displayName()), null);
        }
        InvitedDeeds.Summary deed = deeds.summary(inv.deedId()).orElseThrow(FriendsProblem::gone);
        boolean showDescription = viewer != null && viewer != inv.inviterId();
        return new Description(inviter, inv.kind(), messages.deed(inviter.displayName(), deed),
                showDescription ? deed : new InvitedDeeds.Summary(deed.inviterDidIt(), deed.points(), null));
    }

    /**
     * Accepts a working invitation: the two become friends, and a deed invitation hands its deed
     * over and stops working. The row lock makes simultaneous acceptances of one deed invitation
     * queue; all but the first then find it used.
     */
    // @spec FRND-INV-005, FRND-INV-006, FRND-INV-007, FRND-INV-008, FRND-INV-009, FRND-INV-010, FRND-INV-011
    // @spec FRND-DINV-002, FRND-DINV-004
    @Transactional
    public User accept(String token, long me) {
        Invitation inv = working(token, true).orElseThrow(FriendsProblem::gone);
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
            return inviter;
        }
        if (deeds.summary(inv.deedId()).isEmpty()) {
            throw FriendsProblem.gone();
        }
        jdbc.update("UPDATE invitations SET used_by = ?, used_at = now() WHERE id = ?", me, inv.id());
        friendships.befriend(inv.inviterId(), me);
        deeds.handOver(inv.deedId(), me);
        return inviter;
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
