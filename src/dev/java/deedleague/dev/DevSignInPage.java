package deedleague.dev;

import deedleague.accounts.SignedInUser;
import deedleague.accounts.Users;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The development sign-in page and its two forms: sign in as a made-up person, and remove them all.
 * Routed by {@link DevSignInConfiguration} as functional endpoints, not as an annotated controller,
 * so component scanning of the application's packages never picks it up.
 */
public class DevSignInPage {

    static final String BAD_NAME = "Please enter a name of 1 to 60 characters.";
    /** The only pages to return to: an invitation page (as ACCT-SIGNIN-009). */
    static final Pattern INVITATION = Pattern.compile("/join/[A-Za-z0-9_-]{22}");

    private final Users users;
    private final TestPeople people;

    DevSignInPage(Users users, TestPeople people) {
        this.users = users;
        this.people = people;
    }

    RouterFunction<ServerResponse> routes() {
        return RouterFunctions.route()
                .GET(DevSignInConfiguration.PATH, this::page)
                .POST(DevSignInConfiguration.PATH, this::signIn)
                .POST(DevSignInConfiguration.PATH + "/remove", this::removeAll)
                .build();
    }

    // @spec ACCT-DEV-002, ACCT-DEV-005
    ServerResponse page(ServerRequest request) {
        return page(request.servletRequest(), request.param("return").orElse(null), "");
    }

    // @spec ACCT-DEV-006, ACCT-DEV-007, ACCT-DEV-008
    ServerResponse signIn(ServerRequest request) {
        HttpServletRequest req = request.servletRequest();
        String returnPage = request.param("return").orElse(null);
        Optional<String> name = TestPeople.name(request.param("name").orElse(null));
        if (name.isEmpty()) {
            return page(req, returnPage, BAD_NAME);
        }
        long id = users.recordSignIn(TestPeople.facebookId(name.get()), TestPeople.displayName(name.get()), null);
        signInAs(id, req);
        return ServerResponse.status(HttpStatus.FOUND).location(URI.create(validReturn(returnPage).orElse("/"))).build();
    }

    // @spec ACCT-DEV-009
    ServerResponse removeAll(ServerRequest request) {
        int removed = people.removeAll();
        return page(request.servletRequest(), null, "Removed " + removed + " test people.");
    }

    /** Signs the browser in as the user, as a Facebook sign-in does, with a new session ID. */
    // @spec ACCT-DEV-006
    private static void signInAs(long userId, HttpServletRequest req) {
        HttpSession session;
        if (req.getSession(false) != null) {
            req.changeSessionId();
            session = req.getSession(false);
        } else {
            session = req.getSession(true);
        }
        SignedInUser user = new SignedInUser(userId);
        SecurityContext context = SecurityContextHolder.getContextHolderStrategy().createEmptyContext();
        context.setAuthentication(new OAuth2AuthenticationToken(user, user.getAuthorities(), "dev"));
        SecurityContextHolder.getContextHolderStrategy().setContext(context);
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
    }

    static Optional<String> validReturn(String page) {
        return page != null && INVITATION.matcher(page).matches() ? Optional.of(page) : Optional.empty();
    }

    private ServerResponse page(HttpServletRequest req, String returnPage, String message) {
        CsrfToken token = (CsrfToken) req.getAttribute(CsrfToken.class.getName());
        StringBuilder hidden = new StringBuilder(input(token.getParameterName(), token.getToken()));
        validReturn(returnPage).ifPresent(p -> hidden.append(input("return", p)));

        StringBuilder html = new StringBuilder("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Development sign-in</title>
                <link rel="stylesheet" href="/brand.css">
                <link rel="stylesheet" href="/styles.css">
                </head>
                <body>
                <main>
                <section class="card">
                <h2>Sign in as a test person</h2>
                <p>For trying the app locally. Test people exist only in the local database.</p>
                """);
        html.append("<p id=\"dev-message\" role=\"status\">").append(escape(message)).append("</p>\n");
        html.append("<form id=\"dev-sign-in-form\" method=\"post\" action=\"").append(DevSignInConfiguration.PATH).append("\">\n")
                .append(hidden)
                .append("<p><label for=\"dev-name\">Name</label>\n")
                .append("<input id=\"dev-name\" name=\"name\" type=\"text\" maxlength=\"80\" autocomplete=\"off\" required></p>\n")
                .append("<p><button id=\"dev-sign-in\" type=\"submit\">Sign in</button></p>\n")
                .append("</form>\n");
        var names = people.names();
        if (!names.isEmpty()) {
            html.append("<h2>Test people</h2>\n<ul id=\"test-people\">\n");
            for (String name : names) {
                html.append("<li><form method=\"post\" action=\"").append(DevSignInConfiguration.PATH).append("\">")
                        .append(hidden)
                        .append(input("name", name))
                        .append("<button type=\"submit\" class=\"dev-person secondary\">")
                        .append(escape(TestPeople.displayName(name))).append("</button></form></li>\n");
            }
            html.append("</ul>\n");
        }
        html.append("<form id=\"remove-test-people-form\" method=\"post\" action=\"")
                .append(DevSignInConfiguration.PATH).append("/remove\">\n")
                .append(input(token.getParameterName(), token.getToken()))
                .append("<p><button id=\"remove-test-people\" type=\"submit\" class=\"secondary\">Remove all test people</button></p>\n")
                .append("</form>\n")
                .append("<p><a href=\"/\">Back to the app</a></p>\n")
                .append("</section>\n</main>\n</body>\n</html>\n");
        return ServerResponse.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                .header("Cache-Control", "no-store")
                .body(html.toString());
    }

    private static String input(String name, String value) {
        return "<input type=\"hidden\" name=\"" + escape(name) + "\" value=\"" + escape(value) + "\">";
    }

    private static String escape(String text) {
        return HtmlUtils.htmlEscape(text, "UTF-8");
    }
}
