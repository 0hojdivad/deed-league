package deedleague.accounts;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.util.Optional;

/** The {@code users} table. */
@Repository
public class Users {

    /** The display name used when Facebook gives no name, or a blank one. */
    public static final String FALLBACK_NAME = "Facebook user";

    /** A user record, as the API shows it. */
    public record User(long id, String displayName, String pictureUrl) {
    }

    private final JdbcTemplate jdbc;

    public Users(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records a sign-in: creates the user record for a new Facebook ID, or refreshes the name,
     * picture and last sign-in time of an existing one. One statement, so simultaneous first
     * sign-ins cannot create two records. Returns the user's DeedLeague ID.
     */
    // @spec ACCT-USER-001, ACCT-USER-002, ACCT-USER-003, ACCT-USER-004, ACCT-USER-005
    public long recordSignIn(String facebookId, String name, String pictureUrl) {
        String displayName = StringUtils.hasText(name) ? name.strip() : FALLBACK_NAME;
        Long id = jdbc.queryForObject("""
                INSERT INTO users (facebook_id, display_name, picture_url, created_at, last_signed_in_at)
                VALUES (?, ?, ?, now(), now())
                ON CONFLICT (facebook_id) DO UPDATE
                    SET display_name = EXCLUDED.display_name,
                        picture_url = EXCLUDED.picture_url,
                        last_signed_in_at = EXCLUDED.last_signed_in_at
                RETURNING id
                """, Long.class, facebookId, displayName, StringUtils.hasText(pictureUrl) ? pictureUrl : null);
        return id;
    }

    public Optional<User> find(long id) {
        return jdbc.query("SELECT id, display_name, picture_url FROM users WHERE id = ?",
                (rs, n) -> new User(rs.getLong("id"), rs.getString("display_name"), rs.getString("picture_url")), id)
                .stream().findFirst();
    }

    /** The Facebook ID of a user record, if it exists. Never sent to the web client. */
    public Optional<String> facebookId(long id) {
        return jdbc.queryForList("SELECT facebook_id FROM users WHERE id = ?", String.class, id).stream().findFirst();
    }

    public boolean exists(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE id = ?)", Boolean.class, id));
    }
}
