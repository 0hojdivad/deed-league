package deedleague.platform;

import deedleague.dev.LocalDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The embedded PostgreSQL that `./gradlew bootRun` uses for local development. */
@ExtendWith(OutputCaptureExtension.class)
class LocalDatabaseTest {

    @TempDir
    Path data;

    private static String query(String url, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url); ResultSet rs = c.createStatement().executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    // @spec PLAT-DB-003
    @Test
    void bootRunStartsEmbeddedPostgres18WhenNoDatabaseIsConfigured() throws Exception {
        try (LocalDatabase db = LocalDatabase.start(data.resolve("postgres"))) {
            assertTrue(query(db.jdbcUrl(), "SHOW server_version").startsWith("18."), "not PostgreSQL 18");
        }
        String build = Files.readString(Path.of("build.gradle.kts"));
        assertTrue(build.matches("(?s).*tasks\\.bootRun\\s*\\{[^}]*dev\\.runtimeClasspath.*"),
                "bootRun does not run with the dev source set");
        Path registration = Path.of("src/dev/resources/META-INF/spring.factories");
        assertTrue(Files.exists(registration) && Files.readString(registration).contains("deedleague.dev."),
                "the dev source set registers nothing with Spring Boot");
    }

    // @spec PLAT-DB-004
    @Test
    void dataIsKeptAndReused() throws Exception {
        Path dir = data.resolve("postgres");
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            try (Connection c = DriverManager.getConnection(db.jdbcUrl())) {
                c.createStatement().execute("CREATE TABLE kept (a int); INSERT INTO kept VALUES (7)");
            }
        }
        assertTrue(Files.isDirectory(dir), "data directory not created");
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            assertEquals("7", query(db.jdbcUrl(), "SELECT a FROM kept"), "data not reused on the next run");
        }
    }

    // @spec PLAT-DB-005
    @Test
    void gitIgnoresTheDataDirectory() throws IOException {
        assertTrue(Files.readString(Path.of(".gitignore")).lines().map(String::strip)
                .anyMatch(l -> l.equals(".data/") || l.equals("/.data/") || l.equals(".data")), ".gitignore does not exclude .data/");
    }

    // @spec PLAT-DB-006
    @Test
    void listensOnAFreePortChosenAtStartup() throws Exception {
        try (LocalDatabase a = LocalDatabase.start(data.resolve("a")); LocalDatabase b = LocalDatabase.start(data.resolve("b"))) {
            assertNotEquals(a.port(), b.port(), "two local databases got the same port");
            assertTrue(a.jdbcUrl().contains(":" + a.port() + "/"), "JDBC URL does not use the chosen port");
            assertEquals("1", query(a.jdbcUrl(), "SELECT 1"));
        }
    }

    // @spec PLAT-DB-007
    @Test
    void logsTheJdbcUrl(CapturedOutput output) {
        try (LocalDatabase db = LocalDatabase.start(data.resolve("postgres"))) {
            assertTrue(output.getAll().contains(db.jdbcUrl()), "JDBC URL not logged");
        }
    }

    // @spec PLAT-DB-008
    @Test
    void failsClearlyWhenTheDirectoryIsInUse() {
        Path dir = data.resolve("postgres");
        try (LocalDatabase first = LocalDatabase.start(dir)) {
            RuntimeException e = assertThrows(RuntimeException.class, () -> LocalDatabase.start(dir).close());
            assertTrue(e.getMessage() != null && e.getMessage().contains("in use") && e.getMessage().contains(dir.getFileName().toString()),
                    "failure does not say the directory is in use: " + e.getMessage());
        }
    }
}
