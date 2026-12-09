package deedleague.groups;

import deedleague.support.TestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The migration that adds groups, run over a database already holding deeds. */
class GroupsMigrationTest {

    private static Flyway flyway(String url, String target) {
        var config = Flyway.configure().dataSource(url, TestDatabase.USER, TestDatabase.PASSWORD).locations("classpath:db/migration");
        if (target != null) {
            config = config.target(target);
        }
        return config.load();
    }

    // @spec GRP-DATA-001
    @Test
    void addsGroupsAndMarksExistingDeedsAsNotCouplesDeeds() throws SQLException {
        String url = TestDatabase.newDatabase("grpmig");
        flyway(url, "4").migrate();
        try (Connection c = DriverManager.getConnection(url, TestDatabase.USER, TestDatabase.PASSWORD); Statement s = c.createStatement()) {
            s.execute("INSERT INTO users (facebook_id, display_name, created_at, last_signed_in_at) VALUES ('m1', 'One', now(), now()), ('m2', 'Two', now(), now())");
            s.execute("INSERT INTO deeds (creator_id, other_id, creator_did_it, description, points, happened_on, status, created_at, changed_at) "
                    + "SELECT min(id), max(id), true, 'Old deed', 5, current_date, 'confirmed', now(), now() FROM users");
        }
        flyway(url, null).migrate();
        try (Connection c = DriverManager.getConnection(url, TestDatabase.USER, TestDatabase.PASSWORD); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT couple_deed FROM deeds")) {
                assertTrue(r.next());
                assertEquals(false, r.getBoolean(1));
                assertTrue(!r.wasNull(), "couple_deed is null for an existing deed");
            }
            for (String table : List.of("groups", "group_members", "group_invitations", "group_removals",
                    "group_dismissed_suggestions", "spouse_proposals")) {
                try (ResultSet r = s.executeQuery("SELECT to_regclass('public." + table + "') IS NOT NULL")) {
                    r.next();
                    assertTrue(r.getBoolean(1), "no table " + table);
                }
            }
        }
    }

    // @spec GRP-DATA-001
    @Test
    void groupsComeInANewMigration() throws IOException {
        List<String> names;
        try (Stream<Path> s = Files.list(Path.of("src/main/resources/db/migration"))) {
            names = s.map(p -> p.getFileName().toString()).sorted().toList();
        }
        assertTrue(names.stream().anyMatch(n -> n.startsWith("V5__")), "no V5 migration: " + names);
        for (String earlier : List.of("V1__", "V2__", "V3__", "V4__")) {
            String file = names.stream().filter(n -> n.startsWith(earlier)).findFirst().orElseThrow();
            String text = Files.readString(Path.of("src/main/resources/db/migration", file));
            assertTrue(!text.contains("group"), file + " was changed to add groups");
        }
    }
}
