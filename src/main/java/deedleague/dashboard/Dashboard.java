package deedleague.dashboard;

import deedleague.accounts.Users.User;
import deedleague.groups.Groups;
import deedleague.groups.SpouseGroups;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The dashboard's figures for one person and range: totals given and received, the spouse balance
 * and its running line, and the head of each friends group's leaderboard. It only reads.
 * Design: docs/intent/dashboard/dashboard-design.md
 */
@Service
public class Dashboard {

    static final int TOP = 3;

    /**
     * Counted deeds of {@code me}, each with its doer and recipient: confirmed (an open removal request
     * does not change that), and on or after {@code from} when given. Parameters: me, me, from, from.
     */
    private static final String COUNTED = """
            SELECT CASE WHEN d.creator_did_it THEN d.creator_id ELSE d.other_id END AS doer,
                   CASE WHEN d.creator_did_it THEN d.other_id ELSE d.creator_id END AS recipient,
                   d.points, d.happened_on
            FROM deeds d
            WHERE d.status = 'confirmed' AND (d.creator_id = ? OR d.other_id = ?)
              AND (?::date IS NULL OR d.happened_on >= ?::date)
            """;

    private final JdbcTemplate jdbc;
    private final Groups groups;
    private final SpouseGroups spouses;

    public Dashboard(JdbcTemplate jdbc, Groups groups, SpouseGroups spouses) {
        this.jdbc = jdbc;
        this.groups = groups;
        this.spouses = spouses;
    }

    // @spec DASH-API-001, DASH-API-002, DASH-API-003
    public Map<String, Object> of(long me, String fromValue) {
        LocalDate from = Groups.from(fromValue);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totals", totals(me, from));
        body.put("spouse", spouse(me, from));
        body.put("groups", groups(me, fromValue));
        return body;
    }

    /** Points and deeds given and received; couple's deeds count like any other. */
    // @spec DASH-TOT-001, DASH-API-004, DASH-API-005
    private Map<String, Object> totals(long me, LocalDate from) {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(points) FILTER (WHERE doer = ?), 0) AS points_given,
                       coalesce(sum(points) FILTER (WHERE recipient = ?), 0) AS points_received,
                       count(*) FILTER (WHERE doer = ?) AS deeds_given,
                       count(*) FILTER (WHERE recipient = ?) AS deeds_received
                FROM (""" + COUNTED + ") c", (rs, n) -> {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("pointsGiven", rs.getInt("points_given"));
            t.put("pointsReceived", rs.getInt("points_received"));
            t.put("deedsGiven", rs.getInt("deeds_given"));
            t.put("deedsReceived", rs.getInt("deeds_received"));
            return t;
        }, me, me, me, me, me, me, from, from);
    }

    /**
     * The partner, the points each did for the other in the range, and the running balance at the end
     * of each day with deeds between them, starting from zero at the range's first day.
     */
    // @spec DASH-SPOUSE-001, DASH-SPOUSE-002, DASH-SPOUSE-003, DASH-API-005
    private Map<String, Object> spouse(long me, LocalDate from) {
        Object partnerValue = spouses.spouse(me).get("partner");
        if (!(partnerValue instanceof User partner)) {
            return null;
        }
        List<long[]> days = new ArrayList<>();
        List<String> dayNames = new ArrayList<>();
        jdbc.query("""
                SELECT happened_on,
                       coalesce(sum(points) FILTER (WHERE doer = ?), 0) AS mine,
                       coalesce(sum(points) FILTER (WHERE doer = ?), 0) AS theirs
                FROM (""" + COUNTED + """
                ) c
                WHERE (doer = ? AND recipient = ?) OR (doer = ? AND recipient = ?)
                GROUP BY happened_on ORDER BY happened_on
                """, rs -> {
            dayNames.add(rs.getObject("happened_on", LocalDate.class).toString());
            days.add(new long[] {rs.getLong("mine"), rs.getLong("theirs")});
        }, me, partner.id(), me, me, from, from, me, partner.id(), partner.id(), me);
        long mine = 0;
        long theirs = 0;
        List<Map<String, Object>> line = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            mine += days.get(i)[0];
            theirs += days.get(i)[1];
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("day", dayNames.get(i));
            entry.put("balance", mine - theirs);
            line.add(entry);
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("partner", partner);
        s.put("mine", mine);
        s.put("theirs", theirs);
        s.put("line", line);
        return s;
    }

    /** Each friends group with its leaderboard's first three rows, and the person's own row when not among them. */
    // @spec DASH-GRP-001, DASH-GRP-002, DASH-GRP-003
    private List<Map<String, Object>> groups(long me, String from) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Groups.Summary g : groups.friendsGroupsOf(me)) {
            List<Map<String, Object>> board = groups.leaderboard(g.id(), me, from);
            List<Map<String, Object>> top = board.subList(0, Math.min(TOP, board.size()));
            Map<String, Object> mine = null;
            for (int i = TOP; i < board.size(); i++) {
                if (((User) board.get(i).get("member")).id() == me) {
                    mine = board.get(i);
                }
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", g.id());
            entry.put("name", g.name());
            entry.put("memberCount", g.memberCount());
            entry.put("top", new ArrayList<>(top));
            entry.put("me", mine);
            out.add(entry);
        }
        return out;
    }
}
