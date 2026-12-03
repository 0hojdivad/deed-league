package deedleague.dev;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The embedded PostgreSQL 18 database that {@code ./gradlew bootRun} uses when no
 * {@code SPRING_DATASOURCE_URL} is set. Its data is kept in a directory between runs.
 */
// @spec PLAT-DB-003, PLAT-DB-004, PLAT-DB-006, PLAT-DB-007, PLAT-DB-008
public final class LocalDatabase implements AutoCloseable {

    private final EmbeddedPostgres postgres;

    private LocalDatabase(EmbeddedPostgres postgres) {
        this.postgres = postgres;
    }

    /**
     * Starts PostgreSQL 18 with its data in {@code dataDirectory} (created if missing, reused if
     * present), on a free port, and logs its JDBC URL. Fails with a message saying the directory is
     * in use when another running process holds it.
     */
    public static LocalDatabase start(Path dataDirectory) {
        Path dir = dataDirectory.toAbsolutePath().normalize();
        failIfInUse(dir);
        try {
            Files.createDirectories(dir);
            EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                    .setDataDirectory(dir)
                    .setCleanDataDirectory(false)
                    .start();
            LocalDatabase db = new LocalDatabase(postgres);
            System.out.println("Local development database (" + dir + "): " + db.jdbcUrl());
            return db;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start the local development database in " + dir, e);
        }
    }

    /**
     * PostgreSQL's lock file names the server's process; if that process is still running, the
     * directory is in use (another bootRun, or a server left running by a crash). A lock whose
     * process has gone is stale, and PostgreSQL clears it itself.
     */
    private static void failIfInUse(Path dir) {
        Path lock = dir.resolve("postmaster.pid");
        if (!Files.isRegularFile(lock)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(lock, StandardCharsets.UTF_8);
            long pid = lines.isEmpty() ? -1 : Long.parseLong(lines.get(0).strip());
            if (pid > 0 && ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
                throw new IllegalStateException("The local development database directory " + dir
                        + " is in use by another process (PostgreSQL process " + pid
                        + "). Stop the other bootRun, or that process, and try again.");
            }
        } catch (IOException | NumberFormatException e) {
            throw new IllegalStateException("The local development database directory " + dir
                    + " is in use or its lock file is unreadable: " + lock, e);
        }
    }

    /** The JDBC URL of the running database, including the user. */
    public String jdbcUrl() {
        return postgres.getJdbcUrl("postgres", "postgres");
    }

    /** The TCP port the database listens on. */
    public int port() {
        return postgres.getPort();
    }

    @Override
    public void close() {
        try {
            postgres.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
