package deedleague.friends;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Reads {@code LINK_SECRET} as the application context starts, before the database is set up, and
 * stops start-up naming it when it is missing or too short. Registers {@link LinkTokens}.
 */
// @spec FRND-LINK-006
@Component
public class LinkSecretSetting implements BeanFactoryPostProcessor, EnvironmentAware {

    static final int MINIMUM_LENGTH = 32;

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        String secret = environment.getProperty("LINK_SECRET");
        if (secret == null || secret.length() < MINIMUM_LENGTH) {
            String message = "DeedLeague cannot start: LINK_SECRET must be set to a secret of at least "
                    + MINIMUM_LENGTH + " characters. Set it as an environment variable, or in a .env file in the working directory.";
            System.err.println(message);
            throw new IllegalStateException(message);
        }
        beanFactory.registerSingleton("linkTokens", new LinkTokens(secret));
    }
}
