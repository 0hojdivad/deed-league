package deedleague.support;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Starts the application in a separate JVM: the built jar, as production does, or the classes with
 * the {@code dev} source set, as {@code ./gradlew bootRun} does.
 */
public final class JarRunner implements AutoCloseable {

    /** Variables the application reads; removed from the child's environment unless a test sets them. */
    private static final List<String> APP_VARIABLES = List.of(
            "SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME", "SPRING_DATASOURCE_PASSWORD",
            "FACEBOOK_CLIENT_ID", "FACEBOOK_CLIENT_SECRET", "SERVER_PORT", "LINK_SECRET",
            "BRAND_NAME", "BRAND_TAGLINE", "BRAND_COLOUR_PRIMARY", "BRAND_COLOUR_SECONDARY", "BRAND_COLOUR_ACCENT",
            "BRAND_LOGO_URL");

    private final Process process;
    private final Path log;

    private JarRunner(Process process, Path log) {
        this.process = process;
        this.log = log;
    }

    public static Path jar() {
        String path = System.getProperty("deedleague.jar");
        assertTrue(path != null, "system property deedleague.jar is not set (run the tests through Gradle)");
        Path jar = Path.of(path);
        assertTrue(Files.exists(jar), "application jar not built: " + jar);
        return jar;
    }

    /** Starts {@code java -jar} in {@code workingDirectory} with exactly the given application variables. */
    public static JarRunner start(Path workingDirectory, Map<String, String> env) {
        try {
            String java = ProcessHandle.current().info().command().orElse("java");
            // Outside the working directory, so a test's temporary directory can be deleted even
            // while Windows still holds the log file open.
            Path log = Files.createTempFile("deedleague-app", ".log");
            log.toFile().deleteOnExit();
            ProcessBuilder pb = new ProcessBuilder(java, "-jar", jar().toString())
                    .directory(workingDirectory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile());
            Map<String, String> e = pb.environment();
            APP_VARIABLES.forEach(e::remove);
            e.putAll(env);
            return new JarRunner(pb.start(), log);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Starts the application from the test classpath plus the {@code dev} source set's resources (so
     * its Spring registration applies), in {@code workingDirectory}, as {@code ./gradlew bootRun}
     * does. {@code env} is the child's complete set of application variables; {@code systemProperties}
     * are passed as {@code -D} options. The child never reads a {@code .env} file.
     */
    public static JarRunner startDevelopment(Path workingDirectory, Map<String, String> env, Map<String, String> systemProperties) {
        try {
            String devResources = System.getProperty("deedleague.dev-resources");
            assertTrue(devResources != null, "system property deedleague.dev-resources is not set (run the tests through Gradle)");
            String javaCommand = ProcessHandle.current().info().command().orElse("java");
            Path log = Files.createTempFile("deedleague-dev", ".log");
            log.toFile().deleteOnExit();
            List<String> command = new java.util.ArrayList<>(List.of(javaCommand, "-cp",
                    System.getProperty("java.class.path") + java.io.File.pathSeparator + devResources,
                    "-Ddeedleague.dotenv.enabled=false"));
            systemProperties.forEach((k, v) -> command.add("-D" + k + "=" + v));
            command.add("deedleague.DeedLeagueApplication");
            ProcessBuilder pb = new ProcessBuilder(command)
                    .directory(workingDirectory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile());
            Map<String, String> e = pb.environment();
            APP_VARIABLES.forEach(e::remove);
            e.putAll(env);
            return new JarRunner(pb.start(), log);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** The JDBC URL of the local development database the application logged at start-up. */
    public String localDatabaseUrl() {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Local development database \\(.*\\): (jdbc:\\S+)").matcher(output());
        assertTrue(m.find(), "the application did not start the local development database:\n" + output());
        return m.group(1);
    }

    /** The common environment for a jar that should start: test database and Facebook credentials. */
    public static Map<String, String> workingEnvironment(String databaseUrl) {
        return Map.of(
                "SPRING_DATASOURCE_URL", databaseUrl,
                "SPRING_DATASOURCE_USERNAME", TestDatabase.USER,
                "SPRING_DATASOURCE_PASSWORD", TestDatabase.PASSWORD,
                "FACEBOOK_CLIENT_ID", AppTest.CLIENT_ID,
                "FACEBOOK_CLIENT_SECRET", AppTest.CLIENT_SECRET,
                "LINK_SECRET", AppTest.LINK_SECRET);
    }

    public static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public String output() {
        try {
            return Files.readString(log, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** Waits for the process to exit and returns its exit code. */
    public int awaitExit(Duration timeout) {
        try {
            if (!process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly().waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
                fail("application did not exit within " + timeout + ":\n" + output());
            }
            return process.exitValue();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    /** Waits until the application answers HTTP on {@code port}; fails if it exits first. */
    public void awaitHttp(int port, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (!process.isAlive()) {
                fail("application exited with " + process.exitValue() + " before serving HTTP:\n" + output());
            }
            if (answers(port)) {
                return;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        fail("application did not serve HTTP on port " + port + " within " + timeout + ":\n" + output());
    }

    /** Kills the PostgreSQL server (and its workers) still holding {@code dataDirectory}, if any. */
    public static void stopLeftoverPostgres(Path dataDirectory) {
        Path lock = dataDirectory.resolve("postmaster.pid");
        try {
            if (!Files.isRegularFile(lock)) {
                return;
            }
            long pid = Long.parseLong(Files.readAllLines(lock, StandardCharsets.UTF_8).get(0).strip());
            ProcessHandle.of(pid).ifPresent(h -> {
                h.descendants().forEach(ProcessHandle::destroyForcibly);
                h.destroyForcibly();
                h.onExit().orTimeout(30, java.util.concurrent.TimeUnit.SECONDS).join();
            });
        } catch (IOException | RuntimeException e) {
            // best effort: the test's temporary directory may then be left behind
        }
    }

    public static boolean answers(int port) {
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create("http://localhost:" + port + "/api/me").toURL().openConnection();
            c.setConnectTimeout(500);
            c.setReadTimeout(2000);
            c.getResponseCode();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void close() {
        // On Windows, destroy() skips shutdown hooks; a local database it leaves running is stopped
        // with stopLeftoverPostgres.
        process.destroy();
        try {
            if (!process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
        }
    }
}
