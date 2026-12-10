package deedleague.dev;

import deedleague.accounts.Users;
import deedleague.webclient.PageHead;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * The development sign-in (accounts design, "Development sign-in"). Registered only by the dev
 * source set, which the jar never contains, and switched on only when {@link LocalDatabaseSetup}
 * started the local database for this run. (Its package is inside the application's component scan,
 * which reaches this class in the tests too; there the property is never set, so it stays off.)
 */
// @spec ACCT-DEV-001, ACCT-DEV-002, ACCT-DEV-003
@AutoConfiguration
@ConditionalOnProperty(name = DevSignInConfiguration.STARTED_PROPERTY, havingValue = "started")
public class DevSignInConfiguration {

    /** Set by {@link LocalDatabaseSetup} when it started the local database. */
    static final String STARTED_PROPERTY = "deedleague.dev.local-database";

    static final String PATH = "/dev/sign-in";

    @Bean
    TestPeople testPeople(JdbcTemplate jdbc, TransactionTemplate transactions) {
        return new TestPeople(jdbc, transactions);
    }

    /** Creates the sample set before the web server starts, when there are no made-up people. */
    // @spec ACCT-DEV-012
    @Bean
    SampleData sampleData(JdbcTemplate jdbc, TransactionTemplate transactions) {
        return new SampleData(jdbc, transactions);
    }

    @Bean
    RouterFunction<ServerResponse> devSignInRoutes(Users users, TestPeople people) {
        return new DevSignInPage(users, people).routes();
    }

    /** Runs before Spring Security, so a request that is not local gets 404 even without a CSRF token. */
    @Bean
    FilterRegistrationBean<LocalOnly> devSignInLocalOnly() {
        FilterRegistrationBean<LocalOnly> registration = new FilterRegistrationBean<>(new LocalOnly());
        registration.addUrlPatterns(PATH, PATH + "/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 100);
        return registration;
    }

    /** Tells the web client the development sign-in exists, on local requests only. */
    // @spec ACCT-DEV-010
    @Bean
    PageHead devSignInTag() {
        return request -> isLocal(request) ? "<meta name=\"deedleague-dev-sign-in\" content=\"" + PATH + "\">" : "";
    }

    /**
     * True when the request comes from {@code 127.0.0.1} or {@code ::1}, as the application sees the
     * address after the forwarded headers it trusts.
     */
    static boolean isLocal(HttpServletRequest request) {
        try {
            InetAddress address = InetAddress.getByName(request.getRemoteAddr());
            return address.equals(InetAddress.getByName("127.0.0.1")) || address.equals(InetAddress.getByName("::1"));
        } catch (UnknownHostException e) {
            return false;
        }
    }

    // @spec ACCT-DEV-004
    static final class LocalOnly extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            if (!isLocal(req)) {
                res.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            chain.doFilter(req, res);
        }
    }
}
