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
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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


    /** Starts the local database in another JVM and waits until it is ready. */
    private static Process startInAnotherJvm(Path dir) throws IOException {
        String java = ProcessHandle.current().info().command().orElse("java");
        Process p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                LocalDatabaseHolder.class.getName(), dir.toString()).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        for (String line; (line = reader.readLine()) != null; ) {
            out.append(line).append(System.lineSeparator());
            if (line.equals("READY")) {
                Thread drain = new Thread(() -> {
                    try {
                        while (reader.readLine() != null) {
                            // keep the pipe drained so the other JVM never blocks on output
                        }
                    } catch (IOException ignored) {
                        // process ended
                    }
                });
                drain.setDaemon(true);
                drain.start();
                return p;
            }
        }
        throw new AssertionError("local database did not start in the other JVM:" + System.lineSeparator() + out);
    }

    /** Kills a JVM without its clean-up, as stopping bootRun does on Windows. */
    private static void killHard(Process p) throws InterruptedException {
        p.destroyForcibly();
        assertTrue(p.waitFor(30, TimeUnit.SECONDS), "JVM did not die");
    }

    private static long serverPid(Path dir) throws IOException {
        return Long.parseLong(Files.readAllLines(dir.resolve("postmaster.pid")).get(0).strip());
    }

    private static boolean alive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    // @spec PLAT-DB-011
    @Test
    void recordsItsOwnProcessAsOwner() throws IOException {
        Path dir = data.resolve("postgres");
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            List<String> lines = Files.readAllLines(LocalDatabase.ownerFile(dir));
            ProcessHandle me = ProcessHandle.current();
            assertEquals(String.valueOf(me.pid()), lines.get(0).strip());
            assertEquals(me.info().startInstant().orElseThrow(), Instant.parse(lines.get(1).strip()));
        }
    }

    // @spec PLAT-DB-012
    @Test
    void stopsALeftoverServerAndStarts() throws Exception {
        Path dir = data.resolve("postgres");
        try (LocalDatabase db = LocalDatabase.start(dir); Connection c = DriverManager.getConnection(db.jdbcUrl())) {
            c.createStatement().execute("CREATE TABLE kept (a int); INSERT INTO kept VALUES (7)");
        }
        killHard(startInAnotherJvm(dir));
        long leftover = serverPid(dir);
        assertTrue(alive(leftover), "test set-up: PostgreSQL did not outlive its JVM");
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            assertFalse(alive(leftover), "leftover PostgreSQL still running");
            assertEquals("7", query(db.jdbcUrl(), "SELECT a FROM kept"), "data lost when stopping the leftover");
        }
    }

    // @spec PLAT-DB-012
    @Test
    void stopsALeftoverServerWithNoRecordedOwner() throws Exception {
        Path dir = data.resolve("postgres");
        killHard(startInAnotherJvm(dir));
        long leftover = serverPid(dir);
        Files.deleteIfExists(dir.resolveSibling(dir.getFileName() + ".owner"));
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            assertFalse(alive(leftover), "leftover PostgreSQL still running");
            assertEquals("1", query(db.jdbcUrl(), "SELECT 1"));
        }
    }

    // @spec PLAT-DB-013
    @Test
    void startsDespiteAStaleLock() throws Exception {
        Path dir = data.resolve("postgres");
        killHard(startInAnotherJvm(dir));
        long server = serverPid(dir);
        ProcessHandle.of(server).ifPresent(h -> {
            h.descendants().forEach(ProcessHandle::destroyForcibly);
            h.destroyForcibly();
        });
        for (int i = 0; i < 100 && alive(server); i++) {
            Thread.sleep(100);
        }
        assertFalse(alive(server), "test set-up: could not kill PostgreSQL");
        assertTrue(Files.exists(dir.resolve("postmaster.pid")), "test set-up: no stale lock left");
        try (LocalDatabase db = LocalDatabase.start(dir)) {
            assertEquals("1", query(db.jdbcUrl(), "SELECT 1"));
        }
    }

    // @spec PLAT-DB-014
    @Test
    void failsClearlyWhenTheLeftoverCannotBeStopped() throws IOException {
        Path dir = data.resolve("postgres");
        LocalDatabase.start(dir).close();
        // A lock naming a running process that is not PostgreSQL: no pg_ctl beside its executable.
        long notPostgres = ProcessHandle.current().pid();
        Files.writeString(dir.resolve("postmaster.pid"), notPostgres + System.lineSeparator() + dir + System.lineSeparator());
        Files.deleteIfExists(dir.resolveSibling(dir.getFileName() + ".owner"));
        RuntimeException e = assertThrows(RuntimeException.class, () -> LocalDatabase.start(dir).close());
        assertTrue(e.getMessage() != null && e.getMessage().contains("in use") && e.getMessage().contains(String.valueOf(notPostgres)),
                "failure does not say the directory is in use and name the process: " + e.getMessage());
        Files.delete(dir.resolve("postmaster.pid"));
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
