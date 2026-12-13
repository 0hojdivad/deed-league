package deedleague.dev;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** The made-up people of the development sign-in: user records whose Facebook ID starts with {@code dev:}. */
public class TestPeople {

    static final String ID_PREFIX = "dev:";
    static final String SUFFIX = " (test)";
    static final int NAME_MAX = 60;
    private static final Pattern TEST_ENDING = Pattern.compile("(?i)\\(test\\)$");

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final TransactionTemplate transactions;

    TestPeople(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.transactions = transactions;
    }

    /**
     * The name to sign in as: trimmed, with one trailing "(test)" (any letter case) removed and trimmed
     * again; empty unless it is 1 to 60 characters on one line.
     */
    // @spec ACCT-DEV-006, ACCT-DEV-007
    static Optional<String> name(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        String name = TEST_ENDING.matcher(typed.strip()).replaceFirst("").strip();
        int length = name.codePointCount(0, name.length());
        if (length < 1 || length > NAME_MAX || name.codePoints().anyMatch(TestPeople::isControl)) {
            return Optional.empty();
        }
        return Optional.of(name);
    }

    private static boolean isControl(int cp) {
        int type = Character.getType(cp);
        return Character.isISOControl(cp) || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }

    /** The Facebook ID of the made-up person with this name: the same for any letter case, in any locale. */
    // @spec ACCT-DEV-006
    static String facebookId(String name) {
        return ID_PREFIX + name.toLowerCase(Locale.ROOT);
    }

    static String displayName(String name) {
        return name + SUFFIX;
    }

    /** Every made-up person's name, alphabetically, ignoring letter case. */
    // @spec ACCT-DEV-005
    List<String> names() {
        return jdbc.queryForList("SELECT display_name FROM users WHERE starts_with(facebook_id, 'dev:')", String.class).stream()
                .map(d -> d.endsWith(SUFFIX) ? d.substring(0, d.length() - SUFFIX.length()) : d)
                .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    /**
     * Deletes every made-up person and everything that involves one, in one transaction, and returns
     * how many people were removed. Real people and everything only between them are untouched.
     */
    // @spec ACCT-DEV-009
    int removeAll() {
        Integer removed = transactions.execute(status -> {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM users WHERE starts_with(facebook_id, 'dev:') ORDER BY id FOR UPDATE", Long.class);
            if (ids.isEmpty()) {
                return 0;
            }
            MapSqlParameterSource p = new MapSqlParameterSource("ids", ids)
                    .addValue("names", ids.stream().map(String::valueOf).toList());
            String doomedDeeds = "SELECT id FROM deeds WHERE creator_id IN (:ids) OR other_id IN (:ids)"
                    + " OR waiting_on IN (:ids) OR removal_asked_by IN (:ids)";
            // Invitations first: a deed invitation refers to its deed.
            named.update("DELETE FROM invitations WHERE inviter_id IN (:ids) OR used_by IN (:ids) OR deed_id IN (" + doomedDeeds + ")", p);
            named.update("DELETE FROM deeds WHERE id IN (" + doomedDeeds + ")", p);
            named.update("DELETE FROM friendships WHERE user_a IN (:ids) OR user_b IN (:ids)", p);
            named.update("DELETE FROM friend_requests WHERE sender_id IN (:ids) OR recipient_id IN (:ids)", p);
            named.update("DELETE FROM facebook_friend_matches WHERE user_id IN (:ids) OR friend_id IN (:ids)", p);
            named.update("DELETE FROM dismissed_suggestions WHERE user_id IN (:ids) OR dismissed_id IN (:ids)", p);
            named.update("DELETE FROM friend_removals WHERE remover_id IN (:ids) OR removed_id IN (:ids)", p);
            // Groups: spouse groups with a test person end; groups left with only test people go; groups
            // they owned pass to the earliest-joined remaining member, as when an owner leaves.
            named.update("DELETE FROM group_invitations WHERE inviter_id IN (:ids) OR invited_id IN (:ids)", p);
            named.update("DELETE FROM group_removals WHERE user_id IN (:ids)", p);
            named.update("DELETE FROM group_dismissed_suggestions WHERE user_id IN (:ids) OR dismissed_id IN (:ids)", p);
            named.update("DELETE FROM spouse_proposals WHERE proposer_id IN (:ids) OR partner_id IN (:ids)", p);
            named.update("DELETE FROM achievements WHERE user_id IN (:ids)", p);
            String doomedGroups = "SELECT g.id FROM groups g WHERE (g.type = 'spouse' AND EXISTS (SELECT 1 FROM group_members m "
                    + "WHERE m.group_id = g.id AND m.user_id IN (:ids))) OR NOT EXISTS (SELECT 1 FROM group_members m "
                    + "WHERE m.group_id = g.id AND m.user_id NOT IN (:ids))";
            named.update("UPDATE invitations SET ended_at = now() WHERE kind = 'group' AND ended_at IS NULL AND group_id IN (" + doomedGroups + ")", p);
            named.update("DELETE FROM groups WHERE id IN (" + doomedGroups + ")", p);
            named.update("DELETE FROM group_members WHERE user_id IN (:ids)", p);
            named.update("""
                    UPDATE groups g SET owner_id = (SELECT m.user_id FROM group_members m WHERE m.group_id = g.id
                                                    ORDER BY m.joined_at, m.user_id LIMIT 1)
                    WHERE g.owner_id IN (:ids)
                    """, p);
            // A session's attributes go with it (ON DELETE CASCADE).
            named.update("DELETE FROM spring_session WHERE principal_name IN (:names)", p);
            return named.update("DELETE FROM users WHERE id IN (:ids)", p);
        });
        return removed == null ? 0 : removed;
    }
}
