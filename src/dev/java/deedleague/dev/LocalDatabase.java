package deedleague.dev;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The embedded PostgreSQL 18 database that {@code ./gradlew bootRun} uses when no
 * {@code SPRING_DATASOURCE_URL} is set. Its data is kept in a directory between runs.
 *
 * <p>While running, it records the application's process ID and start time in an owner file
 * beside the directory. At start-up, PostgreSQL's lock file ({@code postmaster.pid}) decides:
 * a lock whose process has ended is stale and PostgreSQL clears it; a running server whose
 * recorded application is still running means the directory is in use; a running server whose
 * application has ended (on Windows, stopping bootRun leaves PostgreSQL running) is a leftover,
 * stopped with {@code pg_ctl stop} before starting.
 */
// @spec PLAT-DB-003, PLAT-DB-004, PLAT-DB-006, PLAT-DB-007, PLAT-DB-008
// @spec PLAT-DB-011, PLAT-DB-012, PLAT-DB-013, PLAT-DB-014
public final class LocalDatabase implements AutoCloseable {

    private final EmbeddedPostgres postgres;
    private final Path ownerFile;

    private LocalDatabase(EmbeddedPostgres postgres, Path ownerFile) {
        this.postgres = postgres;
        this.ownerFile = ownerFile;
    }

    /**
     * Starts PostgreSQL 18 with its data in {@code dataDirectory} (created if missing, reused if
     * present), on a free port, and logs its JDBC URL.
     */
    public static LocalDatabase start(Path dataDirectory) {
        Path dir = dataDirectory.toAbsolutePath().normalize();
        clearLeftoverServer(dir);
        try {
            Files.createDirectories(dir);
            EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                    .setDataDirectory(dir)
                    .setCleanDataDirectory(false)
                    .start();
            Path owner = ownerFile(dir);
            ProcessHandle me = ProcessHandle.current();
            Files.write(owner, List.of(String.valueOf(me.pid()),
                    me.info().startInstant().map(Instant::toString).orElse("")), StandardCharsets.UTF_8);
            LocalDatabase db = new LocalDatabase(postgres, owner);
            System.out.println("Local development database (" + dir + "): " + db.jdbcUrl());
            return db;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start the local development database in " + dir, e);
        }
    }

    /** Where the application using {@code dataDirectory} records its process ID and start time. */
    public static Path ownerFile(Path dataDirectory) {
        Path dir = dataDirectory.toAbsolutePath().normalize();
        return dir.resolveSibling(dir.getFileName() + ".owner");
    }

    /** Deals with a PostgreSQL server still holding {@code dir}, as the class comment describes. */
    private static void clearLeftoverServer(Path dir) {
        Optional<ProcessHandle> server = lockHolder(dir);
        if (server.isEmpty()) {
            return; // no lock, or a stale one PostgreSQL clears itself
        }
        long pid = server.get().pid();
        if (ownerIsRunning(dir)) {
            throw inUse(dir, pid, "another bootRun is using it");
        }
        stopLeftover(dir, server.get());
    }

    /** The running process named in PostgreSQL's lock file, if there is one. */
    private static Optional<ProcessHandle> lockHolder(Path dir) {
        Path lock = dir.resolve("postmaster.pid");
        if (!Files.isRegularFile(lock)) {
            return Optional.empty();
        }
        try {
            List<String> lines = Files.readAllLines(lock, StandardCharsets.UTF_8);
            long pid = Long.parseLong(lines.get(0).strip());
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("The local development database directory " + dir
                    + " is in use or its lock file is unreadable: " + lock, e);
        }
    }

    /** True when the recorded application exists with the recorded start time (Windows reuses IDs). */
    private static boolean ownerIsRunning(Path dir) {
        Path owner = ownerFile(dir);
        if (!Files.isRegularFile(owner)) {
            return false;
        }
        try {
            List<String> lines = Files.readAllLines(owner, StandardCharsets.UTF_8);
            long pid = Long.parseLong(lines.get(0).strip());
            String recordedStart = lines.size() > 1 ? lines.get(1).strip() : "";
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                    .map(h -> recordedStart.isEmpty()
                            || h.info().startInstant().map(s -> s.equals(Instant.parse(recordedStart))).orElse(true))
                    .orElse(false);
        } catch (IOException | RuntimeException e) {
            return false; // an unreadable owner file records no running application
        }
    }

    /** Stops a leftover server with the pg_ctl beside its executable, in fast mode. */
    private static void stopLeftover(Path dir, ProcessHandle server) {
        long pid = server.pid();
        Optional<Path> pgCtl = server.info().command().map(Path::of).map(Path::getParent)
                .map(bin -> bin.resolve(isWindows() ? "pg_ctl.exe" : "pg_ctl"))
                .filter(Files::isRegularFile);
        if (pgCtl.isEmpty()) {
            throw inUse(dir, pid, "it is not a PostgreSQL server this application can stop");
        }
        System.out.println("Stopping a leftover local development database (PostgreSQL process " + pid + ") ...");
        try {
            Process stop = new ProcessBuilder(pgCtl.get().toString(), "stop", "-D", dir.toString(), "-m", "fast", "-w", "-t", "60")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!stop.waitFor(90, TimeUnit.SECONDS) || stop.exitValue() != 0) {
                throw inUse(dir, pid, "pg_ctl stop did not stop it");
            }
            server.onExit().get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
            throw inUse(dir, pid, "it did not exit after pg_ctl stop");
        } catch (IOException e) {
            throw inUse(dir, pid, "pg_ctl stop could not be run");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw inUse(dir, pid, "interrupted while stopping it");
        }
    }

    private static IllegalStateException inUse(Path dir, long pid, String why) {
        return new IllegalStateException("The local development database directory " + dir
                + " is in use by PostgreSQL process " + pid + " (" + why + "). Stop the other bootRun,"
                + " or end process " + pid + ", and try again.");
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("win");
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
            Files.deleteIfExists(ownerFile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
