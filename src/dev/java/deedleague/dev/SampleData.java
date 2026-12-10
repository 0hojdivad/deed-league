package deedleague.dev;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The development sample set (accounts design, "Sample data"): five made-up people with friendships,
 * a spouse group, two friends groups and 20 deeds, made directly in the local database whenever the
 * application starts with no made-up people in it. It runs once every bean exists, before the web
 * server starts, so no request can see half of it; and in one transaction, so a failure leaves
 * nothing behind. A failure is logged and the application starts without the set.
 */
// @spec ACCT-DEV-012, ACCT-DEV-013, ACCT-DEV-019
public class SampleData implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(SampleData.class);

    static final List<String> PEOPLE = List.of("Alex", "Sam", "Jo", "Priya", "Tom");

    /** A sample deed: who did it for whom, what, points, how many days ago, and its state. */
    record Deed(String doer, String recipient, String description, int points, int daysAgo, State state) {
    }

    enum State { COUPLE, CONFIRMED, REMOVAL_ASKED, DECLINED, PENDING }

    /** The deed Alex recorded as thanks rather than Jo recording it. */
    static final String RECORDED_BY_RECIPIENT = "Lent a phone charger for the day";

    // @spec ACCT-DEV-018
    static final List<Deed> DEEDS = List.of(
            new Deed("Alex", "Sam", "Breakfast in bed", 30, 2, State.COUPLE),
            new Deed("Sam", "Alex", "Took the bins out without being asked", 5, 1, State.COUPLE),
            new Deed("Sam", "Alex", "Planned a surprise date night", 75, 20, State.COUPLE),
            new Deed("Alex", "Sam", "Assembled the flat-pack wardrobe", 50, 60, State.COUPLE),
            new Deed("Alex", "Jo", "A lift to the airport", 30, 4, State.CONFIRMED),
            new Deed("Jo", "Alex", RECORDED_BY_RECIPIENT, 5, 10, State.CONFIRMED),
            new Deed("Priya", "Alex", "Picked up shopping", 10, 3, State.CONFIRMED),
            new Deed("Tom", "Alex", "Helped move house", 50, 150, State.CONFIRMED),
            new Deed("Alex", "Tom", "Cooked dinner", 20, 40, State.CONFIRMED),
            new Deed("Alex", "Priya", "Helped with a CV", 30, 70, State.CONFIRMED),
            new Deed("Jo", "Priya", "Bought a coffee", 1, 0, State.CONFIRMED),
            new Deed("Priya", "Jo", "Watered the plants for a week", 20, 25, State.CONFIRMED),
            new Deed("Priya", "Tom", "Looked after the pets for a week", 75, 90, State.CONFIRMED),
            new Deed("Tom", "Priya", "Fixed a flat tyre", 20, 6, State.CONFIRMED),
            new Deed("Sam", "Jo", "Lent a ladder", 5, 12, State.CONFIRMED),
            new Deed("Jo", "Sam", "Cooked dinner", 20, 200, State.CONFIRMED),
            new Deed("Tom", "Priya", "Washed the car", 10, 15, State.REMOVAL_ASKED),
            new Deed("Tom", "Alex", "Remembered a birthday", 100, 8, State.DECLINED),
            new Deed("Jo", "Alex", "Fed the cat at the weekend", 10, 1, State.PENDING),
            new Deed("Alex", "Sam", "Did the washing-up when it was their turn", 10, 0, State.PENDING));

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    SampleData(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            Boolean made = transactions.execute(status -> createIfNoTestPeople());
            if (Boolean.TRUE.equals(made)) {
                log.info("Development sample data created: {}, with friendships, groups and {} deeds", PEOPLE, DEEDS.size());
            }
        } catch (RuntimeException e) {
            log.error("Development sample data could not be created; starting without it", e);
        }
    }

    /** Creates the sample set unless any made-up person exists; true if it did. Call inside a transaction. */
    // @spec ACCT-DEV-012, ACCT-DEV-013
    boolean createIfNoTestPeople() {
        Boolean any = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE starts_with(facebook_id, 'dev:'))", Boolean.class);
        if (Boolean.TRUE.equals(any)) {
            return false;
        }
        Map<String, Long> id = people();
        friendships(id);
        groups(id);
        deeds(id, LocalDate.now(ZoneOffset.UTC));
        return true;
    }

    /** The five people, each as the development sign-in would make them. */
    // @spec ACCT-DEV-014
    private Map<String, Long> people() {
        Map<String, Long> id = new HashMap<>();
        for (String name : PEOPLE) {
            id.put(name, jdbc.queryForObject("""
                    INSERT INTO users (facebook_id, display_name, picture_url, created_at, last_signed_in_at)
                    VALUES (?, ?, NULL, now(), now()) RETURNING id
                    """, Long.class, TestPeople.facebookId(name), TestPeople.displayName(name)));
        }
        return id;
    }

    // @spec ACCT-DEV-015
    private void friendships(Map<String, Long> id) {
        String[][] pairs = {{"Alex", "Sam"}, {"Alex", "Jo"}, {"Alex", "Priya"}, {"Alex", "Tom"}, {"Sam", "Jo"}, {"Jo", "Priya"},
                {"Priya", "Tom"}};
        for (String[] p : pairs) {
            jdbc.update("INSERT INTO friendships (user_a, user_b, created_at) VALUES (least(?, ?), greatest(?, ?), now())",
                    id.get(p[0]), id.get(p[1]), id.get(p[0]), id.get(p[1]));
        }
        jdbc.update("INSERT INTO friend_requests (sender_id, recipient_id, status, sent_at) VALUES (?, ?, 'pending', now())",
                id.get("Tom"), id.get("Sam"));
    }

    /** The spouse group and the two friends groups, members joining a second apart in the order listed. */
    // @spec ACCT-DEV-016, ACCT-DEV-017
    private void groups(Map<String, Long> id) {
        long spouse = jdbc.queryForObject("INSERT INTO groups (type, created_at) VALUES ('spouse', now()) RETURNING id", Long.class);
        join(spouse, true, id, "Alex", "Sam");
        long five = friendsGroup("Five-a-side", id.get("Alex"));
        join(five, false, id, "Alex", "Jo", "Priya", "Tom");
        long book = friendsGroup("Book Club", id.get("Jo"));
        join(book, false, id, "Jo", "Sam", "Priya");
        jdbc.update("INSERT INTO group_invitations (group_id, inviter_id, invited_id, status, sent_at) VALUES (?, ?, ?, 'pending', now())",
                five, id.get("Alex"), id.get("Sam"));
    }

    private long friendsGroup(String name, long owner) {
        return jdbc.queryForObject("INSERT INTO groups (type, name, owner_id, created_at) VALUES ('friends', ?, ?, now()) RETURNING id",
                Long.class, name, owner);
    }

    private void join(long groupId, boolean spouse, Map<String, Long> id, String... names) {
        for (int i = 0; i < names.length; i++) {
            jdbc.update("INSERT INTO group_members (group_id, user_id, joined_at, spouse) VALUES (?, ?, now() + make_interval(secs => ?), ?)",
                    groupId, id.get(names[i]), i, spouse);
        }
    }

    /**
     * The 20 deeds, dated relative to {@code today}; each recorded, last changed and (unless pending)
     * answered at noon UTC on the day it happened.
     */
    // @spec ACCT-DEV-018
    private void deeds(Map<String, Long> id, LocalDate today) {
        for (Deed d : DEEDS) {
            boolean byRecipient = d.description().equals(RECORDED_BY_RECIPIENT);
            long creator = id.get(byRecipient ? d.recipient() : d.doer());
            long other = id.get(byRecipient ? d.doer() : d.recipient());
            LocalDate day = today.minusDays(d.daysAgo());
            String status = switch (d.state()) {
                case COUPLE, CONFIRMED, REMOVAL_ASKED -> "confirmed";
                case DECLINED -> "declined";
                case PENDING -> "pending";
            };
            boolean pending = d.state() == State.PENDING;
            jdbc.update("""
                    INSERT INTO deeds (creator_id, other_id, creator_did_it, description, points, happened_on, status, waiting_on,
                                       changes, removal_asked_by, created_at, changed_at, decided_at, couple_deed)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, (?::date + time '12:00') AT TIME ZONE 'UTC',
                            (?::date + time '12:00') AT TIME ZONE 'UTC',
                            CASE WHEN ? THEN NULL ELSE (?::date + time '12:00') AT TIME ZONE 'UTC' END, ?)
                    """,
                    creator, other, !byRecipient, d.description(), d.points(), day, status,
                    pending ? id.get(d.recipient()) : null,
                    d.state() == State.REMOVAL_ASKED ? id.get(d.recipient()) : null,
                    day, day, pending, day, d.state() == State.COUPLE);
        }
    }
}
