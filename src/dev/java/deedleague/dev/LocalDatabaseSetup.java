package deedleague.dev;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.util.Map;

/**
 * Under {@code ./gradlew bootRun} (the only way this class is on the classpath), starts the local
 * development database when no database URL is configured, and points the application at it.
 */
// @spec PLAT-DB-003, ACCT-DEV-002, ACCT-DEV-003
public class LocalDatabaseSetup implements EnvironmentPostProcessor, Ordered {

    /** Where the data lives, relative to the working directory (the repository root under bootRun). */
    static final String DATA_DIRECTORY = ".data/postgres";

    @Override
    public int getOrder() {
        // After the configuration sources are set up, before the required-settings check.
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (StringUtils.hasText(environment.getProperty("spring.datasource.url"))) {
            return;
        }
        LocalDatabase db = LocalDatabase.start(Path.of(DATA_DIRECTORY));
        Runtime.getRuntime().addShutdownHook(new Thread(db::close, "local-database-shutdown"));
        environment.getPropertySources().addFirst(new MapPropertySource("local development database", Map.of(
                "spring.datasource.url", db.jdbcUrl(),
                "spring.datasource.username", "postgres",
                "spring.datasource.password", "postgres",
                // Switches on the development sign-in (ACCT-DEV-002), only for this run's local database.
                DevSignInConfiguration.STARTED_PROPERTY, "started")));
    }
}
