package deedleague.friends;

import deedleague.accounts.Users;
import deedleague.accounts.Users.User;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Friend requests: sending, answering, cancelling and listing. */
@Service
public class FriendRequests {

    /** A pending request as the API shows it: the other person, and when it was sent. */
    public record Request(long id, User user, String sentAt) {
    }

    /** The outcome of sending: a new pending request, or a friendship made by accepting a crossing request. */
    public record Sent(Request request, User friend) {
    }

    private final JdbcTemplate jdbc;
    private final Friendships friendships;
    private final Suggestions suggestions;
    private final Users users;

    public FriendRequests(JdbcTemplate jdbc, Friendships friendships, Suggestions suggestions, Users users) {
        this.jdbc = jdbc;
        this.friendships = friendships;
        this.suggestions = suggestions;
        this.users = users;
    }

    /**
     * Sends a request to someone currently suggested. A pending request from them is accepted
     * instead. The unique index on pending pairs settles simultaneous sends: the later insert
     * waits for the earlier, finds its request and accepts it.
     */
    // @spec FRND-REQ-001, FRND-REQ-002, FRND-REQ-003, FRND-REQ-004
    @Transactional
    public Sent send(long me, long target) {
        if (acceptIncoming(me, target)) {
            return new Sent(null, user(target));
        }
        if (!suggestions.isSuggested(me, target)) {
            // Their request may have arrived since the first look: it is why they are no longer suggested.
            if (acceptIncoming(me, target)) {
                return new Sent(null, user(target));
            }
            throw new FriendsProblem(HttpStatus.NOT_FOUND, "not_suggested");
        }
        List<Long> inserted = jdbc.queryForList("""
                INSERT INTO friend_requests (sender_id, recipient_id, status, sent_at) VALUES (?, ?, 'pending', now())
                ON CONFLICT DO NOTHING RETURNING id
                """, Long.class, me, target);
        if (inserted.isEmpty()) {
            if (acceptIncoming(me, target)) {
                return new Sent(null, user(target));
            }
            throw new FriendsProblem(HttpStatus.NOT_FOUND, "not_suggested");
        }
        return new Sent(find(inserted.get(0), me), null);
    }

    private boolean acceptIncoming(long me, long from) {
        List<Long> incoming = jdbc.queryForList(
                "SELECT id FROM friend_requests WHERE sender_id = ? AND recipient_id = ? AND status = 'pending' FOR UPDATE",
                Long.class, from, me);
        if (incoming.isEmpty()) {
            return false;
        }
        friendships.befriend(me, from);
        return true;
    }

    /** Accepts an incoming pending request, making the two friends; returns the new friend. */
    // @spec FRND-REQ-006, FRND-REQ-009
    @Transactional
    public User accept(long me, long requestId) {
        List<Long> sender = jdbc.queryForList("""
                UPDATE friend_requests SET status = 'accepted', answered_at = now()
                WHERE id = ? AND recipient_id = ? AND status = 'pending' RETURNING sender_id
                """, Long.class, requestId, me);
        if (sender.isEmpty()) {
            throw noSuchRequest();
        }
        friendships.befriend(me, sender.get(0));
        return user(sender.get(0));
    }

    /** Declines an incoming pending request; the sender is told nothing. */
    // @spec FRND-REQ-007, FRND-REQ-009, FRND-REQ-010
    public void decline(long me, long requestId) {
        if (jdbc.update("UPDATE friend_requests SET status = 'declined', answered_at = now() WHERE id = ? AND recipient_id = ? AND status = 'pending'",
                requestId, me) == 0) {
            throw noSuchRequest();
        }
    }

    /** Cancels an outgoing pending request. */
    // @spec FRND-REQ-008, FRND-REQ-009
    public void cancel(long me, long requestId) {
        if (jdbc.update("UPDATE friend_requests SET status = 'cancelled', answered_at = now() WHERE id = ? AND sender_id = ? AND status = 'pending'",
                requestId, me) == 0) {
            throw noSuchRequest();
        }
    }

    /** Pending requests to the person (incoming) and from them (outgoing), oldest first. */
    // @spec FRND-REQ-005, FRND-REQ-010
    public List<Request> incoming(long me) {
        return list("recipient_id", "sender_id", me);
    }

    public List<Request> outgoing(long me) {
        return list("sender_id", "recipient_id", me);
    }

    private List<Request> list(String mine, String theirs, long me) {
        return jdbc.query("SELECT r.id, r.sent_at, u.id AS uid, u.display_name, u.picture_url FROM friend_requests r "
                        + "JOIN users u ON u.id = r." + theirs + " WHERE r." + mine + " = ? AND r.status = 'pending' ORDER BY r.sent_at, r.id",
                (rs, n) -> new Request(rs.getLong("id"),
                        new User(rs.getLong("uid"), rs.getString("display_name"), rs.getString("picture_url")),
                        rs.getTimestamp("sent_at").toInstant().toString()),
                me);
    }

    private Request find(long id, long me) {
        return list("sender_id", "recipient_id", me).stream().filter(r -> r.id() == id).findFirst()
                .orElseThrow(() -> new IllegalStateException("request " + id + " vanished"));
    }

    private User user(long id) {
        return users.find(id).orElseThrow(() -> new FriendsProblem(HttpStatus.NOT_FOUND, "not_suggested"));
    }

    private static FriendsProblem noSuchRequest() {
        return new FriendsProblem(HttpStatus.NOT_FOUND, "no_such_request");
    }
}
