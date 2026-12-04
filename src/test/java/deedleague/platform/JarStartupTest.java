package deedleague.platform;

import deedleague.support.JarRunner;
import deedleague.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Starts the built jar in its own JVM to check configuration sources and the database connection. */
class JarStartupTest {

    private static final Duration START = Duration.ofSeconds(90);

    @TempDir
    Path cwd;

    private static void writeEnvFile(Path dir, String content) throws IOException {
        Files.writeString(dir.resolve(".env"), content);
    }

    // @spec PLAT-CONF-001, PLAT-DB-001
    @Test
    void readsDotEnvAndConnectsToTheConfiguredDatabase() throws Exception {
        String db = TestDatabase.newDatabase("jar");
        int port = JarRunner.freePort();
        Map<String, String> fromFile = new HashMap<>(JarRunner.workingEnvironment(db));
        fromFile.put("SERVER_PORT", String.valueOf(port));
        StringBuilder env = new StringBuilder();
        fromFile.forEach((k, v) -> env.append(k).append('=').append(v).append('\n'));
        writeEnvFile(cwd, env.toString());

        try (JarRunner app = JarRunner.start(cwd, Map.of())) {
            app.awaitHttp(port, START);
        }
        try (Connection c = DriverManager.getConnection(db, TestDatabase.USER, TestDatabase.PASSWORD);
             ResultSet rs = c.createStatement().executeQuery("SELECT count(*) FROM flyway_schema_history WHERE success")) {
            assertTrue(rs.next() && rs.getInt(1) > 0, "application did not migrate the configured database");
        }
    }

    // @spec PLAT-CONF-002
    @Test
    void environmentVariableBeatsDotEnv() throws Exception {
        int envPort = JarRunner.freePort();
        int filePort = JarRunner.freePort();
        assertNotEquals(envPort, filePort);
        writeEnvFile(cwd, "SERVER_PORT=" + filePort + "\n");
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment(TestDatabase.newDatabase("jar")));
        env.put("SERVER_PORT", String.valueOf(envPort));
        try (JarRunner app = JarRunner.start(cwd, env)) {
            app.awaitHttp(envPort, START);
            assertFalse(JarRunner.answers(filePort), "the .env value was used instead of the environment variable");
        }
    }

    // @spec PLAT-DB-002
    @Test
    void failsAtStartWithoutDatabaseUrl() {
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment("unused"));
        env.remove("SPRING_DATASOURCE_URL");
        try (JarRunner app = JarRunner.start(cwd, env)) {
            assertNotEquals(0, app.awaitExit(START), "application started without SPRING_DATASOURCE_URL");
            assertTrue(app.output().contains("SPRING_DATASOURCE_URL"), "failure does not name SPRING_DATASOURCE_URL:\n" + app.output());
        }
    }

    // @spec PLAT-CONF-003
    @Test
    void emptyValueCountsAsNotSet() {
        Map<String, String> env = new HashMap<>(JarRunner.workingEnvironment("unused"));
        env.put("SPRING_DATASOURCE_URL", "");
        try (JarRunner app = JarRunner.start(cwd, env)) {
            assertNotEquals(0, app.awaitExit(START), "application started with an empty SPRING_DATASOURCE_URL");
            assertTrue(app.output().contains("SPRING_DATASOURCE_URL"),
                    "an empty SPRING_DATASOURCE_URL is not reported as missing:\n" + app.output());
        }
    }

    static boolean databaseHasTable(String url, String table) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, TestDatabase.USER, TestDatabase.PASSWORD);
             ResultSet rs = c.getMetaData().getTables(null, "public", table, null)) {
            return rs.next();
        }
    }
}
