package deedleague.accounts;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;

/** Facebook sign-in, sessions, sign-out, CSRF protection and the treatment of /api requests. */
@Configuration
public class SecurityConfiguration {

    @Bean
    // @spec ACCT-SIGNIN-001, ACCT-SIGNIN-004, ACCT-SIGNIN-005, ACCT-SIGNIN-009, ACCT-SESS-004
    // @spec ACCT-API-002, ACCT-API-003, ACCT-API-004, ACCT-API-005, ACCT-API-006, ACCT-API-007, ACCT-CSRF-001
    SecurityFilterChain securityFilterChain(HttpSecurity http, FacebookUserService facebookUsers, Users users,
                                            CookieSerializer sessionCookies) throws Exception {
        http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/sign-out").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/invitations/*").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                // The web client reads XSRF-TOKEN and sends it back as X-XSRF-TOKEN. The CSRF filter
                // runs before authorization, so a missing token is a 403 whether signed in or not.
                .csrf(c -> c
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> writeError(res, HttpStatus.UNAUTHORIZED, "not_signed_in"))
                        .accessDeniedHandler((req, res, ex) -> writeError(res, HttpStatus.FORBIDDEN, "forbidden")))
                // No saved requests: after sign-in the browser goes to "/" or to the kept invitation page.
                .requestCache(r -> r.disable())
                .oauth2Login(o -> o
                        // A custom login page turns off Spring Security's generated sign-in and sign-out pages;
                        // the web client at "/" is the sign-in screen.
                        .loginPage("/")
                        .userInfoEndpoint(u -> u.userService(facebookUsers))
                        .authorizedClientRepository(new NoAuthorizedClients())
                        .successHandler((req, res, auth) -> res.sendRedirect(KeepReturnPage.take(req).orElse("/")))
                        // Redirect only: an earlier session is left exactly as it was.
                        .failureHandler((req, res, ex) -> res.sendRedirect(KeepReturnPage.take(req).orElse("/") + "?signin=failed")))
                .logout(l -> l
                        .logoutRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/sign-out"))
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .addFilterBefore(new KeepReturnPage(), OAuth2AuthorizationRequestRedirectFilter.class)
                .addFilterAfter(new EndSessionsOfDeletedUsers(users), SecurityContextHolderFilter.class)
                .addFilterAfter(new CsrfCookieOnMe(), CsrfFilter.class)
                .addFilterAfter(new RenewSessionCookie(sessionCookies), AuthorizationFilter.class);
        return http.build();
    }

    private static void writeError(HttpServletResponse response, HttpStatus status, String code) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"" + code + "\"}");
    }

    /** Keeps no Facebook authorized client (and so no access token) anywhere. */
    // @spec ACCT-SIGNIN-006
    static final class NoAuthorizedClients implements OAuth2AuthorizedClientRepository {
        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String id, Authentication p, HttpServletRequest req) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient c, Authentication p, HttpServletRequest req, HttpServletResponse res) {
            // deliberately not stored
        }

        @Override
        public void removeAuthorizedClient(String id, Authentication p, HttpServletRequest req, HttpServletResponse res) {
            // nothing is stored
        }
    }

    /**
     * Keeps the page to return to after this sign-in: {@code ?return=} on the sign-in path, only when
     * it is an invitation page ({@code /join/} and a 22-character token), so it cannot redirect
     * anywhere else. Any other value, or none, clears it.
     */
    // @spec ACCT-SIGNIN-009, FRND-PAGE-002, FRND-PAGE-003
    static final class KeepReturnPage extends OncePerRequestFilter {
        static final String ATTRIBUTE = "deedleague.signin.return";
        static final Pattern INVITATION = Pattern.compile("/join/[A-Za-z0-9_-]{22}");

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            if ("GET".equals(req.getMethod()) && "/oauth2/authorization/facebook".equals(req.getRequestURI())) {
                String page = req.getParameter("return");
                if (page != null && INVITATION.matcher(page).matches()) {
                    req.getSession().setAttribute(ATTRIBUTE, page);
                } else {
                    HttpSession session = req.getSession(false);
                    if (session != null) {
                        session.removeAttribute(ATTRIBUTE);
                    }
                }
            }
            chain.doFilter(req, res);
        }

        /** The kept return page, removed from the session. */
        static Optional<String> take(HttpServletRequest req) {
            HttpSession session = req.getSession(false);
            if (session == null || !(session.getAttribute(ATTRIBUTE) instanceof String page)) {
                return Optional.empty();
            }
            session.removeAttribute(ATTRIBUTE);
            return Optional.of(page);
        }
    }

    /** A session signed in as a user record that no longer exists is ended; the request continues signed out. */
    // @spec ACCT-SESS-006
    static final class EndSessionsOfDeletedUsers extends OncePerRequestFilter {
        private final Users users;

        EndSessionsOfDeletedUsers(Users users) {
            this.users = users;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof SignedInUser user && !users.exists(user.userId())) {
                HttpSession session = req.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();
            }
            chain.doFilter(req, res);
        }
    }

    /** Every response to GET /api/me carries the XSRF-TOKEN cookie, signed in or not. */
    // @spec ACCT-CSRF-002
    static final class CsrfCookieOnMe extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            if ("GET".equals(req.getMethod()) && "/api/me".equals(req.getRequestURI())) {
                CsrfToken token = (CsrfToken) req.getAttribute(CsrfToken.class.getName());
                if (token != null) {
                    token.getToken(); // loading the deferred token writes its cookie
                }
            }
            chain.doFilter(req, res);
        }
    }

    /**
     * Every signed-in /api response re-sends the session cookie with a fresh Max-Age, so the cookie
     * lasts as long as the session. Runs after authorization, so only signed-in /api requests reach
     * it; sign-out is handled earlier and never does.
     */
    // @spec ACCT-SESS-008
    static final class RenewSessionCookie extends OncePerRequestFilter {
        private final CookieSerializer cookies;

        RenewSessionCookie(CookieSerializer cookies) {
            this.cookies = cookies;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            HttpSession session = req.getSession(false);
            if (req.getRequestURI().startsWith("/api/") && session != null
                    && auth != null && auth.getPrincipal() instanceof SignedInUser) {
                cookies.writeCookieValue(new CookieSerializer.CookieValue(req, res, session.getId()));
            }
            chain.doFilter(req, res);
        }
    }
}
