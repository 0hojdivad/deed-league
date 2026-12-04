package deedleague.platform;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import deedleague.support.AppTest;
import deedleague.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks of the running application (started by the test suite). */
class RunningApplicationTest extends AppTest {

    // @spec PLAT-CONF-006
    @Test
    void testsReadNoDotEnvFile() {
        List<String> sources = new ArrayList<>();
        for (PropertySource<?> ps : ((ConfigurableEnvironment) environment).getPropertySources()) {
            sources.add(ps.getName());
        }
        assertTrue(sources.stream().noneMatch(n -> n.contains(".env")), "a .env file was read: " + sources);
    }

    // @spec PLAT-DB-009
    @Test
    void usesAFreshEmbeddedPostgres18ForTheTestRun() {
        String version = jdbc.queryForObject("SHOW server_version", String.class);
        assertTrue(version.startsWith("18."), "test database is PostgreSQL " + version);
        String url = environment.getProperty("spring.datasource.url");
        assertTrue(url.contains("localhost:" + TestDatabase.port() + "/"), "not the test run's embedded database: " + url);
    }

    // @spec PLAT-DB-010
    @Test
    void testDatabaseIsNotTheLocalDevelopmentDatabase() {
        Path data = TestDatabase.dataDirectory().toAbsolutePath().normalize();
        Path local = Path.of(".data").toAbsolutePath().normalize();
        assertFalse(data.startsWith(local), "test database lives in .data: " + data);
    }

    // @spec PLAT-WEB-004
    @Test
    void jvmDefaultTimeZoneIsUtc() {
        assertEquals(ZoneOffset.UTC, TimeZone.getDefault().toZoneId().normalized(),
                "JVM default time zone is " + TimeZone.getDefault().getID());
    }

    // @spec PLAT-MIG-001
    @Test
    void everyMigrationIsAppliedAtStartup() throws IOException {
        long files;
        try (Stream<Path> s = Files.list(Path.of("src/main/resources/db/migration"))) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".sql")).count();
        }
        assertTrue(files > 0, "no migrations");
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class);
        assertEquals(files, applied.longValue(), "not every migration was applied at start-up");
    }

    // @spec PLAT-MIG-005
    @Test
    void timestampColumnsAreTimestamptz() {
        List<String> offending = jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND data_type = 'timestamp without time zone'
                  AND table_name <> 'flyway_schema_history'
                """, String.class);
        assertTrue(offending.isEmpty(), "timestamp columns without time zone: " + offending);
    }

    // @spec PLAT-LOG-001
    @Test
    void logsGoToStandardOutputOnly() {
        assertTrue(environment.getProperty("logging.file.name") == null && environment.getProperty("logging.file.path") == null,
                "a log file is configured");
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).iteratorForAppenders().forEachRemaining(appenders::add);
        assertFalse(appenders.isEmpty(), "root logger has no appender");
        for (Appender<ILoggingEvent> a : appenders) {
            assertTrue(a instanceof ConsoleAppender<ILoggingEvent> c && "System.out".equals(c.getTarget()),
                    "root logger writes somewhere other than standard output: " + a);
        }
    }
}
