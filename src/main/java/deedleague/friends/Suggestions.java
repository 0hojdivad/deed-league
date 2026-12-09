package deedleague.friends;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/** People a person may know: friends of friends and Facebook friend matches. */
@Repository
public class Suggestions {

    /** A suggestion, as the API shows it. */
    public record Suggestion(long id, String displayName, String pictureUrl, String source, int sharedFriends) {
    }

    static final int LIMIT = 50;

    /**
     * Candidates are friends of friends and Facebook matches; everyone the person should never be
     * suggested is filtered out. Parameters: the person's ID, used throughout as {@code me}.
     */
    private static final String QUERY = """
            WITH me AS (SELECT ?::bigint AS id),
            my_friends AS (
                SELECT CASE WHEN f.user_a = me.id THEN f.user_b ELSE f.user_a END AS id
                FROM friendships f, me WHERE f.user_a = me.id OR f.user_b = me.id),
            shared AS (
                SELECT CASE WHEN f.user_a = mf.id THEN f.user_b ELSE f.user_a END AS id, count(DISTINCT mf.id) AS n
                FROM friendships f JOIN my_friends mf ON f.user_a = mf.id OR f.user_b = mf.id
                GROUP BY 1),
            facebook AS (
                SELECT friend_id AS id FROM facebook_friend_matches, me WHERE user_id = me.id),
            candidates AS (SELECT id FROM shared UNION SELECT id FROM facebook)
            SELECT u.id, u.display_name, u.picture_url,
                   CASE WHEN fb.id IS NOT NULL THEN 'facebook' ELSE 'friends' END AS source,
                   coalesce(s.n, 0) AS shared_friends
            FROM candidates c
            JOIN users u ON u.id = c.id
            CROSS JOIN me
            LEFT JOIN shared s ON s.id = c.id
            LEFT JOIN facebook fb ON fb.id = c.id
            WHERE c.id <> me.id
              AND c.id NOT IN (SELECT id FROM my_friends)
              AND NOT EXISTS (SELECT 1 FROM friend_requests r
                              WHERE r.status IN ('pending', 'declined')
                                AND ((r.sender_id = me.id AND r.recipient_id = c.id) OR (r.sender_id = c.id AND r.recipient_id = me.id)))
              AND NOT EXISTS (SELECT 1 FROM dismissed_suggestions d WHERE d.user_id = me.id AND d.dismissed_id = c.id)
              AND NOT EXISTS (SELECT 1 FROM friend_removals x
                              WHERE (x.remover_id = me.id AND x.removed_id = c.id) OR (x.remover_id = c.id AND x.removed_id = me.id))
            """;

    private final JdbcTemplate jdbc;

    public Suggestions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The first 50 suggestions: Facebook matches first, then by shared friends, then by name. */
    // @spec FRND-SUGG-001, FRND-SUGG-002, FRND-SUGG-003, FRND-SUGG-004, FRND-SUGG-005
    public List<Suggestion> of(long userId) {
        return jdbc.query(QUERY + " ORDER BY (fb.id IS NOT NULL) DESC, shared_friends DESC, u.display_name, u.id LIMIT " + LIMIT,
                (rs, n) -> new Suggestion(rs.getLong("id"), rs.getString("display_name"), rs.getString("picture_url"),
                        rs.getString("source"), rs.getInt("shared_friends")),
                userId);
    }

    /** Whether {@code other} is currently suggested to {@code userId} (beyond the first 50 too). */
    public boolean isSuggested(long userId, long other) {
        return !jdbc.queryForList("SELECT id FROM (" + QUERY + ") s WHERE id = ?", Long.class, userId, other).isEmpty();
    }

    /** Stops suggesting {@code dismissed} to {@code userId} only. */
    // @spec FRND-SUGG-006
    public void dismiss(long userId, long dismissed) {
        jdbc.update("INSERT INTO dismissed_suggestions (user_id, dismissed_id, dismissed_at) SELECT ?, id, now() FROM users WHERE id = ? "
                + "ON CONFLICT DO NOTHING", userId, dismissed);
    }
}
