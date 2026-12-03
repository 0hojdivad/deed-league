package deedleague.platform;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;

/**
 * Sets up where configuration comes from, before anything reads it: the optional {@code .env}
 * file, empty values counting as not set, and the UTC time zone.
 *
 * <p>The {@code .env} file is read into a property source of the same kind as the environment
 * variables, so {@code SPRING_DATASOURCE_URL=...} in the file binds exactly as the environment
 * variable would, and it sits just after the environment variables, so they win.
 */
// @spec PLAT-CONF-001, PLAT-CONF-002, PLAT-CONF-003, PLAT-CONF-006, PLAT-WEB-004
public class ConfigurationSources implements EnvironmentPostProcessor, Ordered {

    /** Name of the property source holding the {@code .env} file. */
    public static final String DOTENV_SOURCE = "dotenv [.env]";
    /** Set to {@code false} (the test suite does) to never read a {@code .env} file. */
    public static final String DOTENV_ENABLED = "deedleague.dotenv.enabled";

    @Override
    public int getOrder() {
        // After application.yaml is loaded, before the checks that use the settings.
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        MutablePropertySources sources = environment.getPropertySources();
        String envName = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        PropertySource<?> env = sources.get(envName);
        if (env instanceof EnumerablePropertySource<?> e) {
            sources.replace(envName, new SystemEnvironmentPropertySource(envName, withoutEmptyValues(e)));
        }

        if (!"false".equalsIgnoreCase(environment.getProperty(DOTENV_ENABLED))) {
            Path file = Path.of(System.getProperty("user.dir")).resolve(".env");
            if (Files.isRegularFile(file)) {
                SystemEnvironmentPropertySource dotenv = new SystemEnvironmentPropertySource(DOTENV_SOURCE, readDotEnv(file));
                if (sources.contains(envName)) {
                    sources.addAfter(envName, dotenv);
                } else {
                    sources.addLast(dotenv);
                }
            }
        }
    }

    private static Map<String, Object> withoutEmptyValues(EnumerablePropertySource<?> source) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String name : source.getPropertyNames()) {
            Object value = source.getProperty(name);
            if (value != null && !value.toString().isEmpty()) {
                values.put(name, value);
            }
        }
        return values;
    }

    /** Reads {@code NAME=value} lines as Java properties, leaving out empty values. */
    static Map<String, Object> readDotEnv(Path file) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            String value = properties.getProperty(name).strip();
            if (!value.isEmpty()) {
                values.put(name.strip(), value);
            }
        }
        return values;
    }
}
