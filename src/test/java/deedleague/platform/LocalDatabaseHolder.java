package deedleague.platform;

import deedleague.dev.LocalDatabase;

import java.nio.file.Path;

/**
 * Started in its own JVM by {@link LocalDatabaseTest}: starts the local database in the given
 * directory, prints READY, and waits to be killed, as {@code bootRun} is on Windows.
 */
public final class LocalDatabaseHolder {

    private LocalDatabaseHolder() {
    }

    public static void main(String[] args) throws InterruptedException {
        LocalDatabase.start(Path.of(args[0]));
        System.out.println("READY");
        System.out.flush();
        Thread.sleep(Long.MAX_VALUE);
    }
}
