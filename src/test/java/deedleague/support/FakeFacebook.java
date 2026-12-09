package deedleague.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * A stand-in for Facebook's token endpoint and Graph API {@code /me}, using the JDK's HTTP server.
 *
 * <p>Contract the application is tested against: it builds Facebook's URLs from the properties
 * {@code deedleague.facebook.dialog-base-url} (normally {@code https://www.facebook.com}) and
 * {@code deedleague.facebook.graph-base-url} (normally {@code https://graph.facebook.com}), followed
 * by {@code /<api-version>/dialog/oauth}, {@code /<api-version>/oauth/access_token} and
 * {@code /<api-version>/me}. Tests point both base URLs at this server.
 *
 * <p>A test registers the person Facebook should report for an authorization code with
 * {@link #codeFor}; the token endpoint answers that code with a token, and {@code /me} answers the
 * token with the person.
 *
 * <p>The login dialog ({@code /<api-version>/dialog/oauth}) answers at once, as if the person had
 * acted: it approves as the next person queued with {@link #approveNextDialog}, or, when none is
 * queued, redirects back as if the person had cancelled.
 */
public final class FakeFacebook {

    /** What Facebook reports about a person. A null name or picture is left out of the JSON. */
    public record Person(String id, String name, String pictureUrl) {
    }

    /** A request the fake received. */
    public record Request(String method, String path, String query, String body, String authorization) {
    }

    private static FakeFacebook shared;

    private final HttpServer server;
    private final Map<String, Person> personByCode = new ConcurrentHashMap<>();
    private final Map<String, Person> personByToken = new ConcurrentHashMap<>();
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private final java.util.Queue<Person> dialogApprovals = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Map<String, List<String>> friendsById = new ConcurrentHashMap<>();
    private volatile boolean failTokens;
    private volatile boolean failMe;
    private volatile boolean failFriends;
    /** Friends per page of /me/friends, small so tests exercise paging. */
    public static final int FRIENDS_PAGE_SIZE = 2;

    private FakeFacebook() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", this::handle);
        server.start();
    }

    public static synchronized FakeFacebook shared() {
        if (shared == null) {
            shared = new FakeFacebook();
        }
        return shared;
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Registers the person Facebook reports for a new authorization code, and returns the code. */
    public String codeFor(Person person) {
        String code = "code-" + UUID.randomUUID();
        personByCode.put(code, person);
        return code;
    }

    /** The access token the fake issues for {@code code}. */
    public static String tokenFor(String code) {
        return "fb-access-token-" + code;
    }

    /** The next login dialog approves sign-in as {@code person}. */
    public void approveNextDialog(Person person) {
        dialogApprovals.add(person);
    }

    public void failTokens(boolean fail) {
        failTokens = fail;
    }

    public void failMe(boolean fail) {
        failMe = fail;
    }

    /** The Facebook IDs {@code /me/friends} reports for the person with Facebook ID {@code id}. */
    public void setFriends(String id, List<String> friendIds) {
        friendsById.put(id, List.copyOf(friendIds));
    }

    public void failFriends(boolean fail) {
        failFriends = fail;
    }

    public List<Request> requests() {
        synchronized (requests) {
            return List.copyOf(requests);
        }
    }

    public List<Request> requestsAfter(int count) {
        List<Request> all = requests();
        return all.subList(Math.min(count, all.size()), all.size());
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getRawQuery();
        requests.add(new Request(exchange.getRequestMethod(), path, query, body,
                exchange.getRequestHeaders().getFirst("Authorization")));

        if (path.endsWith("/dialog/oauth")) {
            Map<String, String> q = form(query);
            Person person = dialogApprovals.poll();
            String back = q.get("redirect_uri") + "?state=" + java.net.URLEncoder.encode(q.getOrDefault("state", ""), StandardCharsets.UTF_8)
                    + (person == null ? "&error=access_denied&error_reason=user_denied" : "&code=" + codeFor(person));
            exchange.getResponseHeaders().set("Location", back);
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
            return;
        }
        if (path.endsWith("/oauth/access_token")) {
            String code = form(body).getOrDefault("code", form(query == null ? "" : query).get("code"));
            Person person = code == null ? null : personByCode.get(code);
            if (failTokens || person == null) {
                send(exchange, 400, "{\"error\":{\"message\":\"Invalid verification code\",\"type\":\"OAuthException\"}}");
                return;
            }
            String token = tokenFor(code);
            personByToken.put(token, person);
            send(exchange, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"bearer\",\"expires_in\":5183944}");
            return;
        }
        if (path.endsWith("/me/friends")) {
            // Answers in pages of FRIENDS_PAGE_SIZE; paging.next carries the token, as Facebook's does.
            Map<String, String> q = form(query == null ? "" : query);
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            String token = auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : q.get("access_token");
            Person person = token == null ? null : personByToken.get(token);
            if (failFriends || person == null) {
                send(exchange, 400, "{\"error\":{\"message\":\"Invalid OAuth access token\",\"type\":\"OAuthException\"}}");
                return;
            }
            List<String> all = friendsById.getOrDefault(person.id(), List.of());
            int from = Integer.parseInt(q.getOrDefault("after", "0"));
            int to = Math.min(all.size(), from + FRIENDS_PAGE_SIZE);
            StringBuilder sb = new StringBuilder("{\"data\":[");
            for (int i = from; i < to; i++) {
                sb.append(i > from ? "," : "").append("{\"id\":\"").append(all.get(i)).append("\",\"name\":\"Friend ").append(i).append("\"}");
            }
            sb.append("],\"summary\":{\"total_count\":").append(all.size()).append('}');
            if (to < all.size()) {
                sb.append(",\"paging\":{\"next\":\"").append(baseUrl()).append(path).append("?access_token=")
                        .append(token).append("&after=").append(to).append("\"}");
            }
            send(exchange, 200, sb.append('}').toString());
            return;
        }
        if (path.endsWith("/me")) {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            String token = auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : form(query == null ? "" : query).get("access_token");
            Person person = token == null ? null : personByToken.get(token);
            if (failMe || person == null) {
                send(exchange, 400, "{\"error\":{\"message\":\"Invalid OAuth access token\",\"type\":\"OAuthException\"}}");
                return;
            }
            send(exchange, 200, json(person));
            return;
        }
        send(exchange, 404, "{}");
    }

    private static String json(Person p) {
        StringBuilder sb = new StringBuilder("{\"id\":\"").append(p.id()).append('"');
        if (p.name() != null) {
            sb.append(",\"name\":\"").append(p.name()).append('"');
        }
        if (p.pictureUrl() != null) {
            sb.append(",\"picture\":{\"data\":{\"height\":50,\"is_silhouette\":false,\"url\":\"")
                    .append(p.pictureUrl()).append("\",\"width\":50}}");
        }
        return sb.append('}').toString();
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Parses {@code a=1&b=2} form or query text. */
    public static Map<String, String> form(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        if (text == null || text.isEmpty()) {
            return map;
        }
        for (String pair : text.split("&")) {
            String[] kv = pair.split("=", 2);
            map.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return map;
    }
}
