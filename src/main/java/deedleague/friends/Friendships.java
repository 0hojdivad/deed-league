package deedleague.friends;

import deedleague.accounts.Users.User;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** The {@code friendships} and {@code friend_removals} tables. */
@Repository
public class Friendships {

    static final RowMapper<User> USER = (rs, n) -> new User(rs.getLong("id"), rs.getString("display_name"), rs.getString("picture_url"));

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public Friendships(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    public boolean areFriends(long a, long b) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM friendships WHERE user_a = least(?, ?) AND user_b = greatest(?, ?))",
                Boolean.class, a, b, a, b));
    }

    /** A person's friends, ordered by display name. */
    // @spec FRND-SHIP-001, FRND-SHIP-002
    public List<User> friendsOf(long userId) {
        return jdbc.query("""
                SELECT u.id, u.display_name, u.picture_url
                FROM friendships f JOIN users u ON u.id = CASE WHEN f.user_a = ? THEN f.user_b ELSE f.user_a END
                WHERE f.user_a = ? OR f.user_b = ?
                ORDER BY u.display_name, u.id
                """, USER, userId, userId, userId);
    }

    /**
     * Makes two people friends (once, smaller ID first), settles any pending friend request between
     * them as accepted, and forgets earlier removals between them. Call inside a transaction.
     */
    // @spec FRND-SHIP-001, FRND-SHIP-005, FRND-INV-010
    public void befriend(long a, long b) {
        jdbc.update("INSERT INTO friendships (user_a, user_b, created_at) VALUES (least(?, ?), greatest(?, ?), now()) ON CONFLICT DO NOTHING",
                a, b, a, b);
        jdbc.update("""
                UPDATE friend_requests SET status = 'accepted', answered_at = now()
                WHERE status = 'pending' AND ((sender_id = ? AND recipient_id = ?) OR (sender_id = ? AND recipient_id = ?))
                """, a, b, b, a);
        jdbc.update("DELETE FROM friend_removals WHERE (remover_id = ? AND removed_id = ?) OR (remover_id = ? AND removed_id = ?)",
                a, b, b, a);
    }

    /**
     * Ends a friendship, recording who removed whom, and tells the deeds component in the same
     * transaction. False if they were not friends.
     */
    // @spec FRND-SHIP-003, FRND-SHIP-004, FRND-SHIP-006
    @Transactional
    public boolean remove(long remover, long removed) {
        int ended = jdbc.update("DELETE FROM friendships WHERE user_a = least(?, ?) AND user_b = greatest(?, ?)",
                remover, removed, remover, removed);
        if (ended == 0) {
            return false;
        }
        jdbc.update("""
                INSERT INTO friend_removals (remover_id, removed_id, removed_at) VALUES (?, ?, now())
                ON CONFLICT (remover_id, removed_id) DO UPDATE SET removed_at = EXCLUDED.removed_at
                """, remover, removed);
        events.publishEvent(new FriendshipEnded(remover, removed));
        return true;
    }

    /** Whether {@code remover} removed {@code removed} as a friend since they were last friends. */
    // @spec FRND-INV-011
    public boolean removed(long remover, long removed) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM friend_removals WHERE remover_id = ? AND removed_id = ?)", Boolean.class, remover, removed));
    }
}
