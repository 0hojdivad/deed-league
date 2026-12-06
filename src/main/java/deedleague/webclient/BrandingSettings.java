package deedleague.webclient;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Reads the branding settings as the application context starts, before the database or anything
 * else is set up, so an invalid colour or logo stops start-up straight away with a message naming
 * the variable. The result is registered as the {@link Branding} bean.
 */
// @spec WEB-BRAND-003, WEB-BRAND-004
@Component
public class BrandingSettings implements BeanFactoryPostProcessor, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        Branding branding;
        try {
            branding = Branding.from(environment::getProperty);
        } catch (IllegalStateException e) {
            String message = "DeedLeague cannot start: " + e.getMessage() + ".";
            System.err.println(message);
            throw new IllegalStateException(message, e);
        }
        beanFactory.registerSingleton("branding", branding);
    }
}
