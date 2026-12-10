package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import deedleague.support.JarRunner;
import deedleague.support.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The development sample data, against the application started as {@code ./gradlew bootRun} starts
 * it, in a working directory of its own so its local database starts empty. The tests run in order:
 * the first start, then restarts with and without made-up people, then a start whose sample data
 * cannot be created.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DevSampleDataTest {

    static final List<String> PEOPLE = List.of("Alex", "Sam", "Jo", "Priya", "Tom");

    /** The design's sample deeds: doer, recipient, description, points, days ago, state. */
    record SampleDeed(String doer, String recipient, String description, int points, int daysAgo, String state) {
    }

    static final List<SampleDeed> DEEDS = List.of(
            new SampleDeed("Alex", "Sam", "Breakfast in bed", 30, 2, "couple"),
            new SampleDeed("Sam", "Alex", "Took the bins out without being asked", 5, 1, "couple"),
            new SampleDeed("Sam", "Alex", "Planned a surprise date night", 75, 20, "couple"),
            new SampleDeed("Alex", "Sam", "Assembled the flat-pack wardrobe", 50, 60, "couple"),
            new SampleDeed("Alex", "Jo", "A lift to the airport", 30, 4, "confirmed"),
            new SampleDeed("Jo", "Alex", "Lent a phone charger for the day", 5, 10, "confirmed"),
            new SampleDeed("Priya", "Alex", "Picked up shopping", 10, 3, "confirmed"),
            new SampleDeed("Tom", "Alex", "Helped move house", 50, 150, "confirmed"),
            new SampleDeed("Alex", "Tom", "Cooked dinner", 20, 40, "confirmed"),
            new SampleDeed("Alex", "Priya", "Helped with a CV", 30, 70, "confirmed"),
            new SampleDeed("Jo", "Priya", "Bought a coffee", 1, 0, "confirmed"),
            new SampleDeed("Priya", "Jo", "Watered the plants for a week", 20, 25, "confirmed"),
            new SampleDeed("Priya", "Tom", "Looked after the pets for a week", 75, 90, "confirmed"),
            new SampleDeed("Tom", "Priya", "Fixed a flat tyre", 20, 6, "confirmed"),
            new SampleDeed("Sam", "Jo", "Lent a ladder", 5, 12, "confirmed"),
            new SampleDeed("Jo", "Sam", "Cooked dinner", 20, 200, "confirmed"),
            new SampleDeed("Tom", "Priya", "Washed the car", 10, 15, "removal"),
            new SampleDeed("Tom", "Alex", "Remembered a birthday", 100, 8, "declined"),
            new SampleDeed("Jo", "Alex", "Fed the cat at the weekend", 10, 1, "pending"),
            new SampleDeed("Alex", "Sam", "Did the washing-up when it was their turn", 10, 0, "pending"));

    private static final FakeFacebook facebook = FakeFacebook.shared();
    private static Path workingDirectory;
    private static JarRunner app;
    private static int port;
    private static String databaseUrl;

    @BeforeAll
    static void firstStart() throws IOException {
        workingDirectory = Files.createTempDirectory("deedleague-dev-sample");
        start();
    }

    @AfterAll
    static void stop() {
        if (app != null) {
            app.close();
        }
        JarRunner.stopLeftoverPostgres(workingDirectory.resolve(".data/postgres"));
    }

    static void start() {
        port = JarRunner.freePort();
        app = JarRunner.startDevelopment(workingDirectory,
                Map.of("FACEBOOK_CLIENT_ID", AppTest.CLIENT_ID,
                        "FACEBOOK_CLIENT_SECRET", AppTest.CLIENT_SECRET,
                        "LINK_SECRET", AppTest.LINK_SECRET),
                Map.of("server.port", String.valueOf(port),
                        "deedleague.facebook.dialog-base-url", facebook.baseUrl(),
                        "deedleague.facebook.graph-base-url", facebook.baseUrl()));
        app.awaitHttp(port, Duration.ofMinutes(3));
        databaseUrl = app.localDatabaseUrl();
    }

    /**
     * Stops and starts the application on the same local database. The embedded database commits
     * without waiting for the disk and is stopped by force, so a checkpoint first keeps every commit.
     */
    static void restart() {
        execute("CHECKPOINT");
        app.close();
        JarRunner.stopLeftoverPostgres(workingDirectory.resolve(".data/postgres"));
        start();
    }

    // ---- helpers ----

    static Browser local() {
        return new Browser("http://localhost:" + port);
    }

    static List<Map<String, Object>> rows(String sql, Object... params) {
        try (Connection c = DriverManager.getConnection(databaseUrl); PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                s.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = s.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                List<Map<String, Object>> out = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        row.put(md.getColumnLabel(i), rs.getObject(i));
                    }
                    out.add(row);
                }
                return out;
            }
        } catch (SQLException e) {
            throw new RuntimeException(sql, e);
        }
    }

    static void execute(String sql) {
        try (Connection c = DriverManager.getConnection(databaseUrl); Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new RuntimeException(sql, e);
        }
    }

    static long count(String sql, Object... params) {
        return ((Number) rows(sql, params).get(0).values().iterator().next()).longValue();
    }

    /** The user ID of a sample person, by name. */
    static long id(String name) {
        return ((Number) rows("SELECT id FROM users WHERE facebook_id = ?", "dev:" + name.toLowerCase(java.util.Locale.ROOT))
                .get(0).get("id")).longValue();
    }

    static String name(Object userId) {
        return ((String) rows("SELECT display_name FROM users WHERE id = ?", userId).get(0).get("display_name")).replace(" (test)", "");
    }

    static Optional<String> csrf(String html) {
        Matcher m = Pattern.compile("<input[^>]*name=\"_csrf\"[^>]*value=\"([^\"]*)\"").matcher(html);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    static Browser signInAs(String name) {
        Browser b = local();
        String html = b.get("/dev/sign-in").body();
        Browser.Response r = b.postForm("/dev/sign-in", Map.of("name", name, "_csrf", csrf(html).orElseThrow()));
        assertEquals(302, r.status(), r.body());
        return b;
    }

    static void removeAll() {
        Browser b = local();
        String html = b.get("/dev/sign-in").body();
        assertEquals(200, b.postForm("/dev/sign-in/remove", Map.of("_csrf", csrf(html).orElseThrow())).status());
        assertEquals(0, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"));
    }

    static Set<String> pairs(String sql) {
        Set<String> out = new TreeSet<>();
        for (Map<String, Object> r : rows(sql)) {
            List<Object> v = new ArrayList<>(r.values());
            out.add(name(v.get(0)) + "-" + name(v.get(1)));
        }
        return out;
    }

    static Set<String> unordered(String... pairs) {
        Set<String> out = new TreeSet<>();
        for (String p : pairs) {
            String[] ab = p.split("-");
            out.add(ab[0].compareTo(ab[1]) < 0 ? p : ab[1] + "-" + ab[0]);
        }
        return out;
    }

    static Set<String> friendships() {
        Set<String> out = new TreeSet<>();
        for (String p : pairs("SELECT user_a, user_b FROM friendships")) {
            out.addAll(unordered(p));
        }
        return out;
    }

    // ---- the first start ----

    // @spec ACCT-DEV-012, ACCT-DEV-014
    @Test
    @Order(1)
    void firstStartMakesTheFivePeople() {
        List<Map<String, Object>> dev = rows("SELECT facebook_id, display_name, picture_url FROM users WHERE facebook_id LIKE 'dev:%' ORDER BY id");
        assertEquals(5, dev.size(), dev.toString());
        for (String p : PEOPLE) {
            Map<String, Object> u = rows("SELECT display_name, picture_url FROM users WHERE facebook_id = ?", "dev:" + p.toLowerCase()).get(0);
            assertEquals(p + " (test)", u.get("display_name"));
            assertNull(u.get("picture_url"));
        }
        Browser alex = signInAs("Alex");
        assertEquals(id("Alex"), Json.id(Json.object(alex.get("/api/me").body()).get("id")), "signing in as Alex made another person");
        assertEquals(5, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"));
    }

    // @spec ACCT-DEV-015
    @Test
    @Order(2)
    void friendshipsAndTheFriendRequest() {
        assertEquals(unordered("Alex-Sam", "Alex-Jo", "Alex-Priya", "Alex-Tom", "Sam-Jo", "Jo-Priya", "Priya-Tom"), friendships());
        assertEquals(Set.of("Tom-Sam"), pairs("SELECT sender_id, recipient_id FROM friend_requests WHERE status = 'pending'"));
        assertEquals(1, count("SELECT count(*) FROM friend_requests"));
        Browser sam = signInAs("Sam");
        List<Map<String, Object>> suggestions = Json.array(sam.get("/api/suggestions").body());
        Map<String, Object> priya = suggestions.stream().filter(s -> Json.id(s.get("id")) == id("Priya")).findFirst()
                .orElseThrow(() -> new AssertionError("Priya is not suggested to Sam: " + suggestions));
        assertEquals(2, ((Number) priya.get("sharedFriends")).intValue());
        assertTrue(suggestions.stream().noneMatch(s -> Json.id(s.get("id")) == id("Tom")), "Tom is suggested despite his request");
        assertEquals(1, Json.array(Json.object(sam.get("/api/friend-requests").body()).get("incoming")).size());
    }

    // @spec ACCT-DEV-016
    @Test
    @Order(3)
    void alexAndSamAreASpouseGroup() {
        List<Map<String, Object>> spouse = rows("SELECT g.id FROM groups g WHERE g.type = 'spouse'");
        assertEquals(1, spouse.size());
        assertEquals(Set.of("Alex", "Sam"), new TreeSet<>(rows("SELECT user_id FROM group_members WHERE group_id = ?", spouse.get(0).get("id"))
                .stream().map(r -> name(r.get("user_id"))).toList()));
        Map<String, Object> answer = Json.object(signInAs("Alex").get("/api/spouse").body());
        assertEquals(id("Sam"), Json.id(Json.object(answer.get("partner")).get("id")));
    }

    // @spec ACCT-DEV-017
    @Test
    @Order(4)
    void theTwoFriendsGroups() {
        List<Map<String, Object>> groups = rows("SELECT id, name, owner_id FROM groups WHERE type = 'friends' ORDER BY name");
        assertEquals(2, groups.size(), groups.toString());
        Map<String, Object> book = groups.get(0);
        Map<String, Object> five = groups.get(1);
        assertEquals("Book Club", book.get("name"));
        assertEquals("Jo", name(book.get("owner_id")));
        assertEquals("Five-a-side", five.get("name"));
        assertEquals("Alex", name(five.get("owner_id")));
        assertEquals(List.of("Alex", "Jo", "Priya", "Tom"), rows("SELECT user_id FROM group_members WHERE group_id = ? ORDER BY joined_at, user_id",
                five.get("id")).stream().map(r -> name(r.get("user_id"))).toList());
        assertEquals(List.of("Jo", "Sam", "Priya"), rows("SELECT user_id FROM group_members WHERE group_id = ? ORDER BY joined_at, user_id",
                book.get("id")).stream().map(r -> name(r.get("user_id"))).toList());
        assertEquals(4, count("SELECT count(DISTINCT joined_at) FROM group_members WHERE group_id = ?", five.get("id")),
                "members of Five-a-side did not join one after another");
        List<Map<String, Object>> invites = rows("SELECT group_id, inviter_id, invited_id, status FROM group_invitations");
        assertEquals(1, invites.size(), invites.toString());
        assertEquals(five.get("id"), invites.get(0).get("group_id"));
        assertEquals("Alex", name(invites.get(0).get("inviter_id")));
        assertEquals("Sam", name(invites.get(0).get("invited_id")));
        assertEquals("pending", invites.get(0).get("status"));
        assertEquals(0, count("SELECT count(*) FROM invitations WHERE kind = 'group'"), "a sample group has a link");
    }

    // @spec ACCT-DEV-018
    @Test
    @Order(5)
    void theTwentyDeeds() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        List<Map<String, Object>> deeds = rows("""
                SELECT d.*, CASE WHEN creator_did_it THEN creator_id ELSE other_id END AS doer,
                       CASE WHEN creator_did_it THEN other_id ELSE creator_id END AS recipient
                FROM deeds d""");
        assertEquals(DEEDS.size(), deeds.size());
        for (SampleDeed s : DEEDS) {
            List<Map<String, Object>> match = deeds.stream().filter(d -> s.description().equals(d.get("description"))
                    && name(d.get("doer")).equals(s.doer()) && name(d.get("recipient")).equals(s.recipient())).toList();
            assertEquals(1, match.size(), "deed " + s);
            Map<String, Object> d = match.get(0);
            String what = s.description() + ": ";
            assertEquals(s.points(), ((Number) d.get("points")).intValue(), what + "points");
            LocalDate day = ((java.sql.Date) d.get("happened_on")).toLocalDate();
            assertEquals(today.minusDays(s.daysAgo()), day, what + "day");
            boolean byRecipient = s.description().equals("Lent a phone charger for the day");
            assertEquals(byRecipient ? s.recipient() : s.doer(), name(d.get("creator_id")), what + "creator");
            assertEquals(0, ((Number) d.get("changes")).intValue(), what + "changes");
            OffsetDateTime noon = day.atTime(12, 0).atOffset(ZoneOffset.UTC);
            assertEquals(noon.toInstant(), ((OffsetDateTime) toOffset(d.get("created_at"))).toInstant(), what + "recorded");
            assertEquals(noon.toInstant(), ((OffsetDateTime) toOffset(d.get("changed_at"))).toInstant(), what + "changed");
            boolean couple = s.state().equals("couple");
            assertEquals(couple, d.get("couple_deed"), what + "couple's deed");
            switch (s.state()) {
                case "couple", "confirmed" -> {
                    assertEquals("confirmed", d.get("status"), what + "status");
                    assertNull(d.get("removal_asked_by"), what + "removal");
                    assertEquals(noon.toInstant(), ((OffsetDateTime) toOffset(d.get("decided_at"))).toInstant(), what + "answered");
                }
                case "removal" -> {
                    assertEquals("confirmed", d.get("status"), what + "status");
                    assertEquals("Priya", name(d.get("removal_asked_by")), what + "removal");
                }
                case "declined" -> assertEquals("declined", d.get("status"), what + "status");
                case "pending" -> {
                    assertEquals("pending", d.get("status"), what + "status");
                    assertEquals(s.recipient(), name(d.get("waiting_on")), what + "waiting on");
                    assertNull(d.get("decided_at"), what + "answered");
                }
                default -> throw new AssertionError(s.state());
            }
        }
    }

    static Object toOffset(Object timestamp) {
        if (timestamp instanceof OffsetDateTime o) {
            return o;
        }
        return ((java.sql.Timestamp) timestamp).toInstant().atOffset(ZoneOffset.UTC);
    }

    // ---- restarts ----

    // @spec ACCT-DEV-013
    @Test
    @Order(6)
    void restartingWithThePeopleThereAddsNothing() {
        restart();
        assertEquals(5, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"));
        assertEquals(DEEDS.size(), count("SELECT count(*) FROM deeds"));
        assertEquals(3, count("SELECT count(*) FROM groups"));
    }

    // @spec ACCT-DEV-013
    @Test
    @Order(7)
    void anyMadeUpPersonStopsTheSampleData() {
        removeAll();
        signInAs("Zed");
        restart();
        assertEquals(List.of("dev:zed"), rows("SELECT facebook_id FROM users WHERE facebook_id LIKE 'dev:%'").stream()
                .map(r -> r.get("facebook_id")).toList());
        assertEquals(0, count("SELECT count(*) FROM deeds"));
        assertEquals(0, count("SELECT count(*) FROM groups"));
    }

    // @spec ACCT-DEV-012
    @Test
    @Order(8)
    void removingThenRestartingBringsAFreshSet() {
        removeAll();
        restart();
        assertEquals(5, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"));
        assertEquals(DEEDS.size(), count("SELECT count(*) FROM deeds"));
        assertEquals(3, count("SELECT count(*) FROM groups"));
    }

    // @spec ACCT-DEV-019, ACCT-DEV-012
    @Test
    @Order(9)
    void aSampleThatCannotBeMadeIsLoggedAndLeftOut() {
        removeAll();
        execute("CREATE FUNCTION refuse_sample() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'no groups today'; END $$");
        execute("CREATE TRIGGER refuse_sample BEFORE INSERT ON groups FOR EACH ROW EXECUTE FUNCTION refuse_sample()");
        try {
            restart();
            assertTrue(app.output().contains("sample data could not be created"), "no error logged:\n" + app.output());
            assertTrue(app.output().contains("no groups today"), "the cause is not logged");
            assertEquals(0, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"), "part of the sample was left");
            assertEquals(0, count("SELECT count(*) FROM deeds"));
            assertEquals(200, local().get("/dev/sign-in").status(), "the application did not start properly");
            assertFalse(app.output().contains("APPLICATION FAILED TO START"));
        } finally {
            execute("DROP TRIGGER refuse_sample ON groups");
            execute("DROP FUNCTION refuse_sample()");
        }
    }
}
