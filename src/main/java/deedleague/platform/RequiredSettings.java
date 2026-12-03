package deedleague.platform;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stops start-up, naming every missing variable, when a setting the application cannot run
 * without is not set (or is empty). Runs as the application context starts, before any bean that
 * needs those settings is created, and after every configuration source (including the local
 * development database's URL) is in place.
 */
// @spec PLAT-DB-002, ACCT-SIGNIN-008
@Component
public class RequiredSettings implements BeanFactoryPostProcessor, EnvironmentAware {

    /** Variable name, and the property it must give a value to. */
    private static final Map<String, String> REQUIRED = new LinkedHashMap<>();

    static {
        REQUIRED.put("SPRING_DATASOURCE_URL", "spring.datasource.url");
        REQUIRED.put("FACEBOOK_CLIENT_ID", "FACEBOOK_CLIENT_ID");
        REQUIRED.put("FACEBOOK_CLIENT_SECRET", "FACEBOOK_CLIENT_SECRET");
    }

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        List<String> missing = new ArrayList<>();
        REQUIRED.forEach((variable, property) -> {
            if (!StringUtils.hasText(environment.getProperty(property))) {
                missing.add(variable);
            }
        });
        if (!missing.isEmpty()) {
            String message = "DeedLeague cannot start: these settings are not set: " + String.join(", ", missing)
                    + ". Set them as environment variables, or in a .env file in the working directory.";
            System.err.println(message);
            throw new IllegalStateException(message);
        }
    }
}
