package deedleague.platform;

import deedleague.DeedLeagueApplication;
import deedleague.support.AppTest;
import deedleague.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the application treats its Flyway migrations at start-up. */
class MigrationRulesTest {

    @TempDir
    Path migrations;

    /** Starts the application on {@code databaseUrl}, with its own migrations plus those in {@code migrations}. */
    private ConfigurableApplicationContext start(String databaseUrl) {
        Map<String, Object> props = new HashMap<>(AppTest.properties());
        props.put("spring.datasource.url", databaseUrl);
        props.put("server.port", "0");
        props.put("spring.flyway.locations", "classpath:db/migration,filesystem:" + migrations.toAbsolutePath());
        return new SpringApplicationBuilder(DeedLeagueApplication.class).properties(props).run();
    }

    private static boolean causedByFlyway(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c.getClass().getName().startsWith("org.flywaydb")) {
                return true;
            }
        }
        return false;
    }

    // @spec PLAT-MIG-002
    @Test
    void failingMigrationStopsStartup() throws IOException {
        Files.writeString(migrations.resolve("V900__broken.sql"), "CREATE TABLE broken (;");
        Throwable t = assertThrows(Throwable.class, () -> start(TestDatabase.newDatabase("mig")).close());
        assertTrue(causedByFlyway(t), "start-up failed, but not because of the migration: " + t);
    }

    // @spec PLAT-MIG-003
    @Test
    void editedAppliedMigrationStopsStartup() throws IOException {
        String db = TestDatabase.newDatabase("mig");
        Path file = migrations.resolve("V900__extra.sql");
        Files.writeString(file, "CREATE TABLE extra (a int);");
        start(db).close();

        Files.writeString(file, "CREATE TABLE extra (a int, b int);");
        Throwable t = assertThrows(Throwable.class, () -> start(db).close());
        assertTrue(causedByFlyway(t), "start-up failed, but not because of the edited migration: " + t);
    }

    // @spec PLAT-MIG-004
    @Test
    void migrationFilesAreNamedForFlyway() throws IOException {
        List<String> names;
        try (Stream<Path> s = Files.list(Path.of("src/main/resources/db/migration"))) {
            names = s.map(p -> p.getFileName().toString()).toList();
        }
        assertTrue(!names.isEmpty(), "no migrations");
        List<String> bad = names.stream().filter(n -> !n.matches("V\\d+__[A-Za-z0-9_]+\\.sql")).toList();
        assertTrue(bad.isEmpty(), "badly named migrations: " + bad);
    }
}
