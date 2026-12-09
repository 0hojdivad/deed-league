package deedleague.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A minimal browser for tests: it keeps cookies by hand (so {@code Secure} cookies are kept over
 * plain HTTP, as browsers do for {@code localhost}) and never follows redirects.
 */
public final class Browser {

    /** One response, with the raw {@code Set-Cookie} headers it carried. */
    public record Response(int status, Map<String, List<String>> headers, String body, List<String> setCookies) {

        public Optional<String> header(String name) {
            return headers.entrySet().stream()
                    .filter(e -> e.getKey().equalsIgnoreCase(name))
                    .flatMap(e -> e.getValue().stream())
                    .findFirst();
        }

        public String location() {
            return header("Location").orElseThrow(() -> new AssertionError("no Location header; status " + status + ": " + body));
        }

        /** The raw Set-Cookie header for {@code name}, if this response set it. */
        public Optional<String> setCookie(String name) {
            return setCookies.stream().filter(c -> c.startsWith(name + "=")).findFirst();
        }
    }

    private final String baseUrl;
    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final Map<String, String> cookies = new LinkedHashMap<>();

    public Browser(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Map<String, String> cookies() {
        return cookies;
    }

    public Optional<String> cookie(String name) {
        return Optional.ofNullable(cookies.get(name));
    }

    public void setCookie(String name, String value) {
        cookies.put(name, value);
    }

    public Response get(String path, String... headers) {
        return send("GET", path, headers);
    }

    public Response post(String path, String... headers) {
        return send("POST", path, headers);
    }

    /** POSTs with the CSRF header taken from the XSRF-TOKEN cookie. */
    public Response postWithCsrf(String path) {
        String token = cookie("XSRF-TOKEN").orElseThrow(() -> new AssertionError("no XSRF-TOKEN cookie held"));
        return send("POST", path, "X-XSRF-TOKEN", token);
    }

    /** Sends {@code method} with the CSRF header and, when {@code json} is not null, a JSON body. */
    public Response sendWithCsrf(String method, String path, String json) {
        String token = cookie("XSRF-TOKEN").orElseThrow(() -> new AssertionError("no XSRF-TOKEN cookie held"));
        return json == null
                ? send(method, path, "X-XSRF-TOKEN", token)
                : sendBody(method, path, json, "X-XSRF-TOKEN", token, "Content-Type", "application/json");
    }

    /** POSTs an HTML form: {@code fields} URL-encoded, in order, as {@code application/x-www-form-urlencoded}. */
    public Response postForm(String path, Map<String, String> fields, String... headers) {
        List<String> pairs = new ArrayList<>();
        fields.forEach((k, v) -> pairs.add(java.net.URLEncoder.encode(k, java.nio.charset.StandardCharsets.UTF_8) + "="
                + java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8)));
        String[] all = java.util.Arrays.copyOf(headers, headers.length + 2);
        all[headers.length] = "Content-Type";
        all[headers.length + 1] = "application/x-www-form-urlencoded";
        return sendBody("POST", path, String.join("&", pairs), all);
    }

    public Response send(String method, String path, String... headers) {
        return sendBody(method, path, null, headers);
    }

    private Response sendBody(String method, String path, String body, String... headers) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(path.startsWith("http") ? path : baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        for (int i = 0; i + 1 < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        if (!cookies.isEmpty()) {
            List<String> pairs = new ArrayList<>();
            cookies.forEach((k, v) -> pairs.add(k + "=" + v));
            b.header("Cookie", String.join("; ", pairs));
        }
        try {
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            List<String> setCookies = r.headers().allValues("Set-Cookie");
            for (String sc : setCookies) {
                String pair = sc.split(";", 2)[0];
                String[] kv = pair.split("=", 2);
                String value = kv.length > 1 ? kv[1] : "";
                boolean expired = sc.toLowerCase().contains("max-age=0") || value.isEmpty();
                if (expired) {
                    cookies.remove(kv[0]);
                } else {
                    cookies.put(kv[0], value);
                }
            }
            return new Response(r.statusCode(), r.headers().map(), r.body(), setCookies);
        } catch (IOException | InterruptedException e) {
            throw new RuntimeException(method + " " + path + " failed", e);
        }
    }
}
