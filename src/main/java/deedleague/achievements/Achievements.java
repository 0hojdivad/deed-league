package deedleague.achievements;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Achievements: works out what a person qualifies for from their confirmed deeds and groups, records
 * newly qualified ones as earned (never taking one away), and answers them for the person alone.
 * Design: docs/intent/achievements/achievements-design.md
 */
@Service
public class Achievements {

    /** What an achievement measures, for qualifying and for progress. */
    enum Measure { DONE_ANY, RECEIVED_ANY, POINTS_GIVEN, DEEDS_DONE, WEEK_RUN, PEOPLE, BIG_DEED, TOP_OF_TABLE, COUPLES_DEEDS }

    /** One achievement of the catalogue; {@code target} is the count needed, for those that have one. */
    record Achievement(String key, String name, String emoji, String description, Measure measure, int target) {
        boolean hasProgress() {
            return switch (measure) {
                case POINTS_GIVEN, DEEDS_DONE, WEEK_RUN, PEOPLE, COUPLES_DEEDS -> true;
                default -> false;
            };
        }
    }

    // @spec ACH-CAT-001
    static final List<Achievement> CATALOGUE = List.of(
            new Achievement("first-good-deed", "First good deed", "🌱", "Do your first good deed", Measure.DONE_ANY, 1),
            new Achievement("first-thanks", "First thanks", "💌", "Receive your first good deed", Measure.RECEIVED_ANY, 1),
            new Achievement("helping-hand", "Helping hand", "🤝", "Give 100 points", Measure.POINTS_GIVEN, 100),
            new Achievement("good-egg", "Good egg", "🥚", "Give 500 points", Measure.POINTS_GIVEN, 500),
            new Achievement("legend", "Legend", "🏆", "Give 1000 points", Measure.POINTS_GIVEN, 1000),
            new Achievement("regular", "Regular", "⭐", "Do 10 good deeds", Measure.DEEDS_DONE, 10),
            new Achievement("stalwart", "Stalwart", "💪", "Do 50 good deeds", Measure.DEEDS_DONE, 50),
            new Achievement("centurion", "Centurion", "💯", "Do 100 good deeds", Measure.DEEDS_DONE, 100),
            new Achievement("on-a-roll", "On a roll", "🔥", "Do a good deed every week for 4 weeks", Measure.WEEK_RUN, 4),
            new Achievement("unstoppable", "Unstoppable", "🚀", "Do a good deed every week for 12 weeks", Measure.WEEK_RUN, 12),
            new Achievement("spreading-kindness", "Spreading kindness", "🌈", "Do good deeds for 5 different people", Measure.PEOPLE, 5),
            new Achievement("big-hearted", "Big-hearted", "❤️", "Do a single good deed worth 100 points", Measure.BIG_DEED, 100),
            new Achievement("top-of-the-table", "Top of the table", "👑", "Come top of a group's table for a month", Measure.TOP_OF_TABLE, 1),
            new Achievement("sweethearts", "Sweethearts", "💞", "Do 10 good deeds for your partner", Measure.COUPLES_DEEDS, 10));

    static final int TABLE_MIN_MEMBERS = 3;

    /**
     * The person's counted deeds (confirmed, an open removal request included), each with its doer and
     * recipient. Parameters: me, me.
     */
    private static final String COUNTED = """
            SELECT CASE WHEN d.creator_did_it THEN d.creator_id ELSE d.other_id END AS doer,
                   CASE WHEN d.creator_did_it THEN d.other_id ELSE d.creator_id END AS recipient,
                   d.points, d.happened_on, d.couple_deed
            FROM deeds d
            WHERE d.status = 'confirmed' AND (d.creator_id = ? OR d.other_id = ?)
            """;

    private final JdbcTemplate jdbc;

    public Achievements(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The figures each achievement is measured by, for one person. */
    private Map<Measure, Integer> measures(long me) {
        Map<Measure, Integer> m = new HashMap<>();
        jdbc.query("""
                SELECT coalesce(sum(points) FILTER (WHERE doer = ?), 0) AS points_given,
                       count(*) FILTER (WHERE doer = ?) AS deeds_done,
                       count(*) FILTER (WHERE recipient = ?) AS received,
                       count(DISTINCT recipient) FILTER (WHERE doer = ?) AS people,
                       coalesce(max(points) FILTER (WHERE doer = ?), 0) AS biggest,
                       count(*) FILTER (WHERE doer = ? AND couple_deed) AS couples_deeds
                FROM (""" + COUNTED + ") c", rs -> {
            m.put(Measure.POINTS_GIVEN, rs.getInt("points_given"));
            m.put(Measure.DEEDS_DONE, rs.getInt("deeds_done"));
            m.put(Measure.DONE_ANY, rs.getInt("deeds_done"));
            m.put(Measure.RECEIVED_ANY, rs.getInt("received"));
            m.put(Measure.PEOPLE, rs.getInt("people"));
            m.put(Measure.BIG_DEED, rs.getInt("biggest"));
            m.put(Measure.COUPLES_DEEDS, rs.getInt("couples_deeds"));
        }, me, me, me, me, me, me, me, me);
        m.put(Measure.WEEK_RUN, longestWeekRun(me));
        m.put(Measure.TOP_OF_TABLE, topOfATable(me) ? 1 : 0);
        return m;
    }

    /** The longest run of consecutive Monday-to-Sunday weeks, at any time, each with a counted deed the person did. */
    // @spec ACH-EARN-004
    private int longestWeekRun(long me) {
        List<LocalDate> weeks = jdbc.queryForList("SELECT DISTINCT date_trunc('week', happened_on)::date AS week FROM (" + COUNTED
                + ") c WHERE doer = ? ORDER BY week", LocalDate.class, me, me, me);
        int longest = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate week : weeks) {
            run = previous != null && previous.plusWeeks(1).equals(week) ? run + 1 : 1;
            longest = Math.max(longest, run);
            previous = week;
        }
        return longest;
    }

    /**
     * Whether, in some calendar month that ended before this month began, the person had the most
     * points (alone or tied, and more than zero) in a friends group of three or more current members,
     * counting the group's leaderboard deeds of that month.
     */
    // @spec ACH-EARN-007
    private boolean topOfATable(long me) {
        LocalDate thisMonth = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        List<Long> groups = jdbc.queryForList("""
                SELECT g.id FROM groups g JOIN group_members m ON m.group_id = g.id AND m.user_id = ?
                WHERE g.type = 'friends' AND (SELECT count(*) FROM group_members x WHERE x.group_id = g.id) >= ?
                """, Long.class, me, TABLE_MIN_MEMBERS);
        for (long group : groups) {
            Boolean top = jdbc.queryForObject("""
                    WITH members AS (SELECT user_id AS id FROM group_members WHERE group_id = ?),
                    counted AS (
                        SELECT CASE WHEN d.creator_did_it THEN d.creator_id ELSE d.other_id END AS doer, d.points,
                               date_trunc('month', d.happened_on) AS month
                        FROM deeds d
                        WHERE d.status = 'confirmed' AND NOT d.couple_deed
                          AND d.creator_id IN (SELECT id FROM members) AND d.other_id IN (SELECT id FROM members)
                          AND d.happened_on < ?::date),
                    totals AS (SELECT month, doer, sum(points) AS points FROM counted GROUP BY month, doer)
                    SELECT EXISTS (SELECT 1 FROM totals t WHERE t.doer = ? AND t.points > 0
                                   AND t.points = (SELECT max(o.points) FROM totals o WHERE o.month = t.month))
                    """, Boolean.class, group, thisMonth, me);
            if (Boolean.TRUE.equals(top)) {
                return true;
            }
        }
        return false;
    }

    private static boolean qualifies(Achievement a, Map<Measure, Integer> m) {
        return m.get(a.measure()) >= a.target();
    }

    private record Earned(OffsetDateTime at, boolean seen) {
    }

    /**
     * Records every achievement the person now qualifies for and has not yet earned, then answers all
     * of them: earned first (most recent first, catalogue order among equals), then the rest.
     */
    // @spec ACH-REC-001, ACH-REC-002, ACH-REC-003, ACH-API-001, ACH-API-002, ACH-EARN-001, ACH-EARN-002, ACH-EARN-003
    // @spec ACH-EARN-005, ACH-EARN-006, ACH-EARN-008
    public List<Map<String, Object>> of(long me) {
        Map<Measure, Integer> m = measures(me);
        for (Achievement a : CATALOGUE) {
            if (qualifies(a, m)) {
                jdbc.update("INSERT INTO achievements (user_id, key, earned_at) VALUES (?, ?, now()) ON CONFLICT DO NOTHING", me, a.key());
            }
        }
        Map<String, Earned> earned = new HashMap<>();
        jdbc.query("SELECT key, earned_at, seen_at FROM achievements WHERE user_id = ?",
                rs -> {
                    earned.put(rs.getString("key"), new Earned(rs.getObject("earned_at", OffsetDateTime.class), rs.getObject("seen_at") != null));
                }, me);
        List<Achievement> order = new ArrayList<>(CATALOGUE);
        Comparator<Achievement> byEarned = Comparator.comparing((Achievement a) -> !earned.containsKey(a.key()))
                .thenComparing(a -> earned.containsKey(a.key()) ? earned.get(a.key()).at().toInstant() : java.time.Instant.EPOCH,
                        Comparator.reverseOrder())
                .thenComparingInt(CATALOGUE::indexOf);
        order.sort(byEarned);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Achievement a : order) {
            Earned e = earned.get(a.key());
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("key", a.key());
            view.put("name", a.name());
            view.put("emoji", a.emoji());
            view.put("description", a.description());
            view.put("earnedAt", e == null ? null : e.at().toInstant().toString());
            view.put("new", e != null && !e.seen());
            Map<String, Object> progress = null;
            if (e == null && a.hasProgress()) {
                progress = new LinkedHashMap<>();
                progress.put("current", Math.min(m.get(a.measure()), a.target() - 1));
                progress.put("target", a.target());
            }
            view.put("progress", progress);
            out.add(view);
        }
        return out;
    }

    /** Marks those of the named achievements the person has earned as seen; other keys are ignored. */
    // @spec ACH-API-003
    public void seen(long me, Object keys) {
        if (!(keys instanceof List<?> list)) {
            return;
        }
        for (Object k : list) {
            if (k instanceof String key) {
                jdbc.update("UPDATE achievements SET seen_at = now() WHERE user_id = ? AND key = ? AND seen_at IS NULL", me, key);
            }
        }
    }
}
