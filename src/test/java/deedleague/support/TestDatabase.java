package deedleague.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One embedded PostgreSQL 18 server for the whole test run, in a fresh temporary directory
 * (PLAT-DB-009), never in {@code .data/postgres} (PLAT-DB-010). Each user of it gets its own database.
 */
public final class TestDatabase {

    public static final String USER = "postgres";
    public static final String PASSWORD = "postgres";

    private static EmbeddedPostgres server;
    private static Path dataDirectory;
    private static final AtomicInteger COUNTER = new AtomicInteger();

    private TestDatabase() {
    }

    public static synchronized EmbeddedPostgres server() {
        if (server == null) {
            try {
                dataDirectory = Files.createTempDirectory("deedleague-test-pg");
                server = EmbeddedPostgres.builder()
                        .setDataDirectory(dataDirectory)
                        .setCleanDataDirectory(true)
                        .start();
            } catch (IOException e) {
                throw new RuntimeException("could not start the test database", e);
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    server.close();
                } catch (IOException ignored) {
                    // best effort at JVM exit
                }
            }));
        }
        return server;
    }

    public static Path dataDirectory() {
        server();
        return dataDirectory;
    }

    public static int port() {
        return server().getPort();
    }

    /** Creates a new, empty database and returns its JDBC URL (without credentials). */
    public static String newDatabase(String prefix) {
        String name = prefix + "_" + COUNTER.incrementAndGet();
        try (Connection c = server().getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + name);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        return "jdbc:postgresql://localhost:" + port() + "/" + name;
    }
}
