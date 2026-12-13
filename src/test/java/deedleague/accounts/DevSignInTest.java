package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import deedleague.support.JarRunner;
import deedleague.support.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The development sign-in, against the application started as {@code ./gradlew bootRun} starts it:
 * the dev source set on the classpath and no database URL, so it starts the local database (in a
 * temporary working directory). The application runs with a Turkish default locale, so lower-casing
 * that depends on the locale shows.
 *
 * <p>Page contract ({@code /dev/sign-in}): the form {@code #dev-sign-in-form} (POST
 * {@code /dev/sign-in}) with {@code input#dev-name[name=name]}, a hidden {@code _csrf}, a hidden
 * {@code return} when one was given, and {@code button#dev-sign-in}; one form per made-up person
 * (POST {@code /dev/sign-in}) with a hidden {@code name} and the same hidden fields, and a
 * {@code button.dev-person} showing their display name; the form {@code #remove-test-people-form}
 * (POST {@code /dev/sign-in/remove}) with {@code button#remove-test-people}; and {@code #dev-message}
 * holding the outcome message.
 */
class DevSignInTest {

    static final String META = "<meta name=\"deedleague-dev-sign-in\" content=\"/dev/sign-in\">";
    static final String BAD_NAME = "Please enter a name of 1 to 60 characters.";
    static final String JOIN = "/join/" + "AbCdEfGhIjKlMnOpQrSt_-";
    static final String NOT_LOCAL = "192.168.1.20";

    private static final FakeFacebook facebook = FakeFacebook.shared();
    private static Path workingDirectory;
    private static JarRunner app;
    private static int port;
    private static String databaseUrl;

    record Person(long id, Browser http) {
    }

    @BeforeAll
    static void startDevelopmentRun() throws IOException {
        workingDirectory = Files.createTempDirectory("deedleague-dev-run");
        port = JarRunner.freePort();
        app = JarRunner.startDevelopment(workingDirectory,
                Map.of("FACEBOOK_CLIENT_ID", AppTest.CLIENT_ID,
                        "FACEBOOK_CLIENT_SECRET", AppTest.CLIENT_SECRET,
                        "LINK_SECRET", AppTest.LINK_SECRET),
                Map.of("server.port", String.valueOf(port),
                        "deedleague.facebook.dialog-base-url", facebook.baseUrl(),
                        "deedleague.facebook.graph-base-url", facebook.baseUrl(),
                        "user.language", "tr",
                        "user.country", "TR"));
        app.awaitHttp(port, Duration.ofMinutes(3));
        databaseUrl = app.localDatabaseUrl();
    }

    @AfterAll
    static void stopDevelopmentRun() {
        if (app != null) {
            app.close();
        }
        JarRunner.stopLeftoverPostgres(workingDirectory.resolve(".data/postgres"));
    }

    // ---- helpers ----

    static Browser local() {
        return new Browser("http://localhost:" + port);
    }

    static String unique() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    static Optional<String> hidden(String html, String name) {
        Matcher m = Pattern.compile("<input[^>]*name=\"" + Pattern.quote(name) + "\"[^>]*>").matcher(html);
        if (!m.find()) {
            return Optional.empty();
        }
        Matcher v = Pattern.compile("value=\"([^\"]*)\"").matcher(m.group());
        return v.find() ? Optional.of(unescape(v.group(1))) : Optional.of("");
    }

    /** A name as Java would write it, for messages. */
    static String show(String s) {
        return "\"" + s.replace("\n", "\\n").replace("\t", "\\t").replace("\u0007", "\\u0007") + "\"";
    }

    static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }

    static String page(Browser b, String path) {
        Browser.Response r = b.get(path);
        assertEquals(200, r.status(), "GET " + path + ": " + r.body());
        return r.body();
    }

    /** Opens {@code pagePath}, then posts the sign-in form with {@code name} and the page's hidden fields. */
    static Browser.Response devSignIn(Browser b, String pagePath, String name) {
        String html = page(b, pagePath);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("name", name);
        form.put("_csrf", hidden(html, "_csrf").orElseThrow(() -> new AssertionError("no _csrf field on the page")));
        hidden(html, "return").ifPresent(v -> form.put("return", v));
        return b.postForm("/dev/sign-in", form);
    }

    static Browser.Response devSignIn(Browser b, String name) {
        return devSignIn(b, "/dev/sign-in", name);
    }

    static String path(Browser.Response r) {
        return URI.create(r.location()).getPath();
    }

    /** Signs in as a made-up person and returns them with a browser holding the CSRF cookie. */
    static Person testPerson(String name) {
        Browser b = local();
        Browser.Response r = devSignIn(b, name);
        assertEquals(302, r.status(), "development sign-in: " + r.body());
        return me(b);
    }

    /** Signs in as a real person through the (fake) Facebook flow. */
    static Person realPerson(String name) {
        Browser b = local();
        FakeFacebook.Person p = new FakeFacebook.Person(String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())), name,
                "https://scontent.example/pic-" + UUID.randomUUID() + ".jpg");
        Browser.Response start = b.get("/oauth2/authorization/facebook");
        assertEquals(302, start.status(), start.body());
        String state = FakeFacebook.form(URI.create(start.location()).getRawQuery()).get("state");
        Browser.Response back = b.get("/login/oauth2/code/facebook?code=" + facebook.codeFor(p) + "&state=" + state);
        assertEquals(302, back.status(), back.body());
        return me(b);
    }

    static Person me(Browser b) {
        Browser.Response me = b.get("/api/me");
        assertEquals(200, me.status(), "not signed in: " + me.body());
        return new Person(Json.id(Json.object(me.body()).get("id")), b);
    }

    static Map<String, Object> user(long id) {
        return rows("SELECT facebook_id, display_name, picture_url, last_signed_in_at FROM users WHERE id = ?", id).get(0);
    }

    static List<Map<String, Object>> rows(String sql, Object... params) {
        try (Connection c = DriverManager.getConnection(databaseUrl); PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                s.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = s.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                List<Map<String, Object>> out = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        row.put(md.getColumnLabel(i), rs.getObject(i));
                    }
                    out.add(row);
                }
                return out;
            }
        } catch (SQLException e) {
            throw new RuntimeException(sql, e);
        }
    }

    static long count(String sql, Object... params) {
        return ((Number) rows(sql, params).get(0).values().iterator().next()).longValue();
    }

    static String token(String link) {
        return link.substring(link.lastIndexOf('/') + 1);
    }

    static String inviteLink(Person p) {
        Browser.Response r = p.http().get("/api/invite-link");
        assertEquals(200, r.status(), r.body());
        return (String) Json.object(r.body()).get("url");
    }

    static void accept(Person p, String link) {
        Browser.Response r = p.http().sendWithCsrf("POST", "/api/invitations/" + token(link) + "/accept", null);
        assertEquals(200, r.status(), "accepting " + link + ": " + r.body());
    }

    static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    static Map<String, Object> deed(Person creator, String with, String description) {
        Browser.Response r = creator.http().sendWithCsrf("POST", "/api/deeds", "{" + with + ",\"iDidIt\":true,\"description\":\""
                + description + "\",\"points\":5,\"happenedOn\":\"" + today() + "\"}");
        assertEquals(201, r.status(), "recording a deed: " + r.body());
        return Json.object(r.body());
    }

    static void ok(Browser.Response r) {
        assertTrue(r.status() == 200 || r.status() == 201 || r.status() == 204, r.status() + " " + r.body());
    }

    static Browser.Response remove(Browser b) {
        String html = page(b, "/dev/sign-in");
        return b.postForm("/dev/sign-in/remove", Map.of("_csrf", hidden(html, "_csrf").orElseThrow()));
    }

    // ---- ACCT-DEV-002 / 005 ----

    // @spec ACCT-DEV-002, ACCT-DEV-005
    @Test
    void pageIsServedWithTheFormAndRemoveButton() {
        String html = page(local(), "/dev/sign-in");
        assertTrue(html.contains("id=\"dev-sign-in-form\""), html);
        assertTrue(html.contains("id=\"dev-name\""), html);
        assertTrue(html.contains("id=\"dev-sign-in\""), html);
        assertTrue(html.contains("id=\"remove-test-people\""), html);
        assertTrue(hidden(html, "_csrf").isPresent(), "no CSRF field");
    }

    // @spec ACCT-DEV-005, ACCT-USER-007
    @Test
    void existingPeopleAreButtonsInAlphabeticalOrderPostingTheirNames() {
        String s = unique();
        testPerson("bea " + s);
        testPerson("Alf " + s);
        testPerson("Cid " + s);
        String html = page(local(), "/dev/sign-in");
        List<String> names = new ArrayList<>();
        Matcher m = Pattern.compile("<input[^>]*name=\"name\"[^>]*value=\"([^\"]*)\"").matcher(html);
        while (m.find()) {
            String n = unescape(m.group(1));
            if (n.endsWith(s)) {
                names.add(n);
            }
        }
        assertEquals(List.of("Alf " + s, "bea " + s, "Cid " + s), names, "people not offered in alphabetical order by name");
        assertTrue(html.contains(">Alf " + s + " (test)<"), "the button does not show the display name");
        assertFalse(html.contains("dev:"), "the page shows a Facebook ID");
    }

    // @spec ACCT-DEV-005
    @Test
    void namesAreEscaped() {
        String s = unique();
        Person p = testPerson("<b>x" + s + "</b> & \"q\"");
        assertEquals("<b>x" + s + "</b> & \"q\" (test)", user(p.id()).get("display_name"));
        String html = page(local(), "/dev/sign-in");
        assertFalse(html.contains("<b>x" + s), "a name is not HTML-escaped");
        assertTrue(html.contains("&lt;b&gt;x" + s), "the name is not shown");
    }

    // ---- ACCT-DEV-004 / 010 ----

    // @spec ACCT-DEV-004
    @Test
    void requestsThatAreNotLocalGet404() {
        Browser b = local();
        assertEquals(404, b.get("/dev/sign-in", "X-Forwarded-For", NOT_LOCAL).status());
        assertEquals(404, b.get("/dev/sign-in/remove", "X-Forwarded-For", NOT_LOCAL).status());
        assertEquals(404, b.get("/dev/sign-in/anything", "X-Forwarded-For", NOT_LOCAL).status());
        // Not 403 for the missing CSRF token: the path does not exist for them at all.
        assertEquals(404, b.postForm("/dev/sign-in", Map.of("name", "Sneaky"), "X-Forwarded-For", NOT_LOCAL).status());
        assertEquals(404, b.postForm("/dev/sign-in/remove", Map.of(), "X-Forwarded-For", NOT_LOCAL).status());
        assertEquals(0, count("SELECT count(*) FROM users WHERE facebook_id = 'dev:sneaky'"));
    }

    // @spec ACCT-DEV-004
    @Test
    void aForwardedLoopbackAddressFromAnotherAddressIsNotLocal() throws IOException {
        Optional<InetAddress> lan = NetworkInterface.networkInterfaces()
                .filter(i -> {
                    try {
                        return i.isUp() && !i.isLoopback();
                    } catch (IOException e) {
                        return false;
                    }
                })
                .flatMap(NetworkInterface::inetAddresses)
                .filter(a -> a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress())
                .findFirst();
        Assumptions.assumeTrue(lan.isPresent(), "this machine has no non-loopback IPv4 address");
        Browser b = new Browser("http://" + lan.get().getHostAddress() + ":" + port);
        Browser.Response r;
        try {
            r = b.get("/dev/sign-in", "X-Forwarded-For", "127.0.0.1");
        } catch (RuntimeException e) {
            Assumptions.abort("cannot reach the application on " + lan.get() + ": " + e);
            return;
        }
        assertEquals(404, r.status(), "a request from " + lan.get() + " claiming to be from 127.0.0.1 was treated as local");
    }

    // @spec ACCT-DEV-010
    @Test
    void localPagesCarryTheTag() {
        for (String p : List.of("/", "/friends", "/deeds", JOIN)) {
            assertTrue(page(local(), p).contains(META), p + " has no development sign-in tag");
        }
    }

    // @spec ACCT-DEV-010
    @Test
    void pagesForOtherAddressesDoNotCarryTheTag() {
        for (String p : List.of("/", JOIN)) {
            Browser.Response r = local().get(p, "X-Forwarded-For", NOT_LOCAL);
            assertEquals(200, r.status());
            assertFalse(r.body().contains("deedleague-dev-sign-in"), p + " carries the tag to another device");
        }
    }

    // ---- ACCT-DEV-006 / 007 ----

    // @spec ACCT-DEV-006
    @Test
    void signingInCreatesTheMadeUpPerson() {
        String s = unique();
        Browser b = local();
        Browser.Response r = devSignIn(b, "  Sam " + s + " (TEST) ");
        assertEquals(302, r.status(), r.body());
        assertEquals("/", path(r));
        Person p = me(b);
        Map<String, Object> u = user(p.id());
        assertEquals("dev:sam " + s, u.get("facebook_id"));
        assertEquals("Sam " + s + " (test)", u.get("display_name"));
        assertNull(u.get("picture_url"));
        assertEquals("Sam " + s + " (test)", Json.object(b.get("/api/me").body()).get("displayName"));
    }

    // @spec ACCT-DEV-006
    @Test
    void theSameNameInAnyCaseIsTheSamePersonWithTheLatestSpelling() throws InterruptedException {
        String s = unique();
        Person first = testPerson("Ivy " + s);
        Object firstSignIn = user(first.id()).get("last_signed_in_at");
        Thread.sleep(20);
        Person again = testPerson("IVY " + s.toUpperCase(java.util.Locale.ROOT));
        assertEquals(first.id(), again.id(), "a different letter case made a different person");
        Map<String, Object> u = user(first.id());
        // Lower-cased without the (Turkish) default locale: "I" becomes "i", not a dotless one.
        assertEquals("dev:ivy " + s, u.get("facebook_id"));
        assertEquals("IVY " + s.toUpperCase(java.util.Locale.ROOT) + " (test)", u.get("display_name"));
        assertNotEquals(firstSignIn, u.get("last_signed_in_at"));
    }

    // @spec ACCT-DEV-006
    @Test
    void sixtyCharactersAreAccepted() {
        String s = unique();
        String name = (s + "x".repeat(60)).substring(0, 60);
        assertEquals(name + " (test)", user(testPerson(name).id()).get("display_name"));
    }

    // @spec ACCT-DEV-006
    @Test
    void signingInReplacesTheSessionWithANewOne() {
        Person real = realPerson("Real Switcher");
        String before = real.http().cookie("SESSION").orElseThrow();
        Browser.Response r = devSignIn(real.http(), "Switcher " + unique());
        assertEquals(302, r.status(), r.body());
        String after = real.http().cookie("SESSION").orElseThrow();
        assertNotEquals(before, after, "the session ID was not changed");
        assertNotEquals(real.id(), me(real.http()).id());
        Browser old = local();
        old.setCookie("SESSION", before);
        assertEquals(401, old.get("/api/me").status(), "the old session still works");
    }

    // @spec ACCT-DEV-007
    @Test
    void namesThatAreNotAcceptedShowTheMessage() {
        for (String bad : List.of("", "   ", "x".repeat(61), "a\nb", "a\tb", "(test)", "  (TEST) ", "\u0007bell")) {
            Browser b = local();
            Browser.Response r = devSignIn(b, bad);
            assertEquals(200, r.status(), "name " + show(bad) + ": " + r.status());
            assertTrue(r.body().contains(BAD_NAME), "no message for " + show(bad));
            assertTrue(r.body().contains("id=\"dev-message\""), "message not in #dev-message");
            assertEquals(401, b.get("/api/me").status(), "signed in with " + show(bad));
        }
    }

    // @spec ACCT-DEV-007, ACCT-DEV-009
    @Test
    void postsWithoutACsrfTokenAre403() {
        String s = unique();
        Browser b = local();
        page(b, "/dev/sign-in");
        assertEquals(403, b.postForm("/dev/sign-in", Map.of("name", "NoToken " + s)).status());
        assertEquals(0, count("SELECT count(*) FROM users WHERE facebook_id = ?", "dev:notoken " + s));
        testPerson("Kept " + s);
        assertEquals(403, b.postForm("/dev/sign-in/remove", Map.of()).status());
        assertEquals(1, count("SELECT count(*) FROM users WHERE facebook_id = ?", "dev:kept " + s));
    }

    // ---- ACCT-DEV-008 ----

    // @spec ACCT-DEV-008
    @Test
    void returnsToAnInvitationPage() {
        Browser.Response r = devSignIn(local(), "/dev/sign-in?return=" + JOIN, "Returner " + unique());
        assertEquals(302, r.status(), r.body());
        assertEquals(JOIN, path(r));
        assertEquals(null, URI.create(r.location()).getQuery());
    }

    // @spec ACCT-DEV-008
    @Test
    void anyOtherReturnGoesHome() {
        for (String ret : List.of("/friends", "/join/short", JOIN + "x", "//evil.example" + JOIN, "https://evil.example" + JOIN)) {
            Browser.Response r = devSignIn(local(), "/dev/sign-in?return=" + java.net.URLEncoder.encode(ret, java.nio.charset.StandardCharsets.UTF_8),
                    "Wanderer " + unique());
            assertEquals(302, r.status(), r.body());
            assertEquals("localhost", URI.create(r.location()).getHost() == null ? "localhost" : URI.create(r.location()).getHost(),
                    "redirected off the site for " + ret);
            assertEquals("/", path(r), "return " + ret);
        }
        // The form's return field is checked again when posted, not only when the page is opened.
        Browser b = local();
        String html = page(b, "/dev/sign-in");
        Browser.Response r = b.postForm("/dev/sign-in", Map.of("name", "Crafty " + unique(),
                "_csrf", hidden(html, "_csrf").orElseThrow(), "return", "/friends"));
        assertEquals(302, r.status(), r.body());
        assertEquals("/", path(r));
    }

    // ---- ACCT-DEV-009 ----

    /** Every row of a table, as comparable strings, with the given columns. */
    static Set<String> table(String sql) {
        return rows(sql).stream()
                .map(r -> r.entrySet().stream()
                        .map(e -> e.getKey() + "=" + (e.getValue() instanceof byte[] b ? java.util.HexFormat.of().formatHex(b) : e.getValue()))
                        .collect(Collectors.joining(", ", "{", "}")))
                .collect(Collectors.toSet());
    }

    // @spec ACCT-DEV-009
    @Test
    void removingDeletesEverythingInvolvingTestPeopleAndKeepsTheRest() {
        String s = unique();
        Person r1 = realPerson("Real One " + s);
        Person r2 = realPerson("Real Two " + s);
        Person t1 = testPerson("Tess " + s);
        Person t2 = testPerson("Theo " + s);

        // Real with real: a friendship and a confirmed deed, which stay.
        accept(r2, inviteLink(r1));
        long realDeed = Json.id(deed(r1, "\"friendId\":" + r2.id(), "Real deed").get("id"));
        ok(r2.http().sendWithCsrf("POST", "/api/deeds/" + realDeed + "/confirm", null));
        // T1 joins through R1's personal link, which stays; then records a deed with R1.
        String r1Link = inviteLink(r1);
        accept(t1, r1Link);
        deed(t1, "\"friendId\":" + r1.id(), "Test deed");
        // R2's deed invitation, accepted by T2: the deed and the invitation go.
        Map<String, Object> invited = deed(r2, "\"inviteeName\":\"Theo\"", "Invited deed");
        accept(t2, (String) invited.get("inviteLink"));
        // R2's unanswered deed invitation stays, with its deed.
        Map<String, Object> unanswered = deed(r2, "\"inviteeName\":\"Nobody Yet\"", "Unanswered deed");
        // A request from T1 to R2 (a friend of a friend), a dismissal of T2 by R1, a removal of T2 by R2,
        // and T1's own personal link.
        ok(t1.http().sendWithCsrf("POST", "/api/friend-requests", "{\"userId\":" + r2.id() + "}"));
        ok(r1.http().sendWithCsrf("POST", "/api/suggestions/" + t2.id() + "/dismiss", null));
        ok(r2.http().sendWithCsrf("DELETE", "/api/friends/" + t2.id(), null));
        inviteLink(t1);

        assertEquals(1, count("SELECT count(*) FROM invitations WHERE used_by = ?", t2.id()), "set-up: deed invitation not used");
        assertEquals(1, count("SELECT count(*) FROM friend_requests WHERE sender_id = ?", t1.id()), "set-up: no request");
        assertEquals(1, count("SELECT count(*) FROM dismissed_suggestions WHERE dismissed_id = ?", t2.id()), "set-up: no dismissal");
        assertEquals(1, count("SELECT count(*) FROM friend_removals WHERE removed_id = ?", t2.id()), "set-up: no removal");
        assertTrue(count("SELECT count(*) FROM spring_session WHERE principal_name = ?", String.valueOf(t1.id())) > 0, "set-up: no session");

        // What should be left: every row not involving a made-up person, as it was. (COALESCE: a null
        // column, such as an unused invitation's used_by, involves no one.)
        List<Long> dev = rows("SELECT id FROM users WHERE facebook_id LIKE 'dev:%'").stream()
                .map(r -> ((Number) r.get("id")).longValue()).toList();
        String devIds = dev.stream().map(String::valueOf).collect(Collectors.joining(","));
        String doomedDeeds = "SELECT id FROM deeds WHERE creator_id IN (" + devIds + ") OR other_id IN (" + devIds
                + ") OR waiting_on IN (" + devIds + ") OR removal_asked_by IN (" + devIds + ")";
        Map<String, String[]> tables = new LinkedHashMap<>();
        tables.put("SELECT * FROM users", new String[] {"id IN (" + devIds + ")"});
        tables.put("SELECT * FROM friendships", new String[] {"user_a IN (" + devIds + ") OR user_b IN (" + devIds + ")"});
        tables.put("SELECT * FROM friend_requests", new String[] {"sender_id IN (" + devIds + ") OR recipient_id IN (" + devIds + ")"});
        tables.put("SELECT * FROM invitations", new String[] {"inviter_id IN (" + devIds + ") OR used_by IN (" + devIds
                + ") OR deed_id IN (" + doomedDeeds + ")"});
        tables.put("SELECT * FROM deeds", new String[] {"id IN (" + doomedDeeds + ")"});
        tables.put("SELECT * FROM facebook_friend_matches", new String[] {"user_id IN (" + devIds + ") OR friend_id IN (" + devIds + ")"});
        tables.put("SELECT * FROM dismissed_suggestions", new String[] {"user_id IN (" + devIds + ") OR dismissed_id IN (" + devIds + ")"});
        tables.put("SELECT * FROM friend_removals", new String[] {"remover_id IN (" + devIds + ") OR removed_id IN (" + devIds + ")"});
        tables.put("SELECT session_id, principal_name FROM spring_session WHERE principal_name IS NOT NULL",
                new String[] {"principal_name IN (" + dev.stream().map(i -> "'" + i + "'").collect(Collectors.joining(",")) + ")"});
        Map<String, Set<String>> expected = new LinkedHashMap<>();
        tables.forEach((sql, involving) -> expected.put(sql, table(sql + (sql.contains("WHERE") ? " AND" : " WHERE") + " NOT COALESCE((" + involving[0] + "), false)")));

        Browser.Response r = remove(local());
        assertEquals(200, r.status(), r.body());
        assertTrue(r.body().contains("Removed " + dev.size() + " test people."), "message: " + r.body());

        assertEquals(0, count("SELECT count(*) FROM users WHERE facebook_id LIKE 'dev:%'"));
        tables.forEach((sql, involving) -> assertEquals(expected.get(sql), table(sql), "rows changed: " + sql));
        assertEquals(1, count("SELECT count(*) FROM invitations WHERE inviter_id = ? AND kind = 'personal' AND ended_at IS NULL", r1.id()),
                "R1's personal link was removed");
        assertEquals(1, count("SELECT count(*) FROM deeds WHERE id = ?", Json.id(unanswered.get("id"))));
        assertEquals(0, count("SELECT count(*) FROM deeds WHERE id = ?", Json.id(invited.get("id"))));
        assertEquals(401, t1.http().get("/api/me").status(), "a removed test person is still signed in");
        assertEquals(200, r1.http().get("/api/me").status(), "a real person was signed out");
        assertEquals(List.of(r2.id()), friendIdsOf(r1));
    }

    static List<Long> friendIdsOf(Person p) {
        Browser.Response r = p.http().get("/api/friends");
        assertEquals(200, r.status(), r.body());
        List<Long> ids = new ArrayList<>(Json.array(r.body()).stream().map(u -> Json.id(u.get("id"))).toList());
        Collections.sort(ids, Comparator.naturalOrder());
        return ids;
    }

    // ---- ACCT-DEV-009: groups ----

    static long createGroup(Person owner, String name) {
        Browser.Response r = owner.http().sendWithCsrf("POST", "/api/groups", "{\"name\":\"" + name + "\"}");
        assertEquals(201, r.status(), r.body());
        return Json.id(Json.object(r.body()).get("id"));
    }

    static String groupLink(Person owner, long groupId) {
        Browser.Response r = owner.http().get("/api/groups/" + groupId + "/invite-link");
        assertEquals(200, r.status(), r.body());
        return (String) Json.object(r.body()).get("url");
    }

    static long groupCount(long groupId) {
        return count("SELECT count(*) FROM groups WHERE id = ?", groupId);
    }

    static List<Long> members(long groupId) {
        return rows("SELECT user_id FROM group_members WHERE group_id = ? ORDER BY user_id", groupId).stream()
                .map(r -> ((Number) r.get("user_id")).longValue()).toList();
    }

    // @spec ACCT-DEV-009
    @Test
    void removingClearsTestPeoplesGroups() {
        String s = unique();
        Person r1 = realPerson("Group Real One " + s);
        Person r2 = realPerson("Group Real Two " + s);
        Person r3 = realPerson("Group Real Three " + s);
        Person t1 = testPerson("Gail " + s);
        Person t2 = testPerson("Gus " + s);

        // Owned by a test person: R2 joins before R1, so R2 takes over.
        long owned = createGroup(t1, "Test owned " + s);
        accept(r2, groupLink(t1, owned));
        accept(r1, groupLink(t1, owned));
        // Only test people: deleted, with its link.
        long testOnly = createGroup(t2, "Test only " + s);
        String testOnlyLink = groupLink(t2, testOnly);
        accept(t1, testOnlyLink);
        // Real people only, with traces of a test person: a removal and a dismissed suggestion.
        long real = createGroup(r1, "Real only " + s);
        accept(r3, groupLink(r1, real));
        accept(t2, inviteLink(r1));
        Browser.Response inv = r1.http().sendWithCsrf("POST", "/api/groups/" + real + "/invitations", "{\"userId\":" + t2.id() + "}");
        assertEquals(201, inv.status(), inv.body());
        ok(t2.http().sendWithCsrf("POST", "/api/group-invitations/" + Json.id(Json.object(inv.body()).get("id")) + "/accept", null));
        ok(r1.http().sendWithCsrf("DELETE", "/api/groups/" + real + "/members/" + t2.id(), null));
        ok(r1.http().sendWithCsrf("POST", "/api/groups/" + real + "/suggestions/" + t1.id() + "/dismiss", null));
        // A spouse group of a test person and a real one, and a pending proposal from a real person to a test one.
        accept(r3, inviteLink(t2));
        Browser.Response proposal = t2.http().sendWithCsrf("POST", "/api/spouse-proposals", "{\"friendId\":" + r3.id() + "}");
        assertEquals(201, proposal.status(), proposal.body());
        ok(r3.http().sendWithCsrf("POST", "/api/spouse-proposals/" + Json.id(Json.object(proposal.body()).get("id")) + "/accept", null));
        ok(r1.http().sendWithCsrf("POST", "/api/spouse-proposals", "{\"friendId\":" + t1.id() + "}"));
        // A pending group invitation from a test person to a real one.
        accept(r3, inviteLink(t1));
        ok(t1.http().sendWithCsrf("POST", "/api/groups/" + owned + "/invitations", "{\"userId\":" + r3.id() + "}"));

        assertEquals(1, count("SELECT count(*) FROM group_removals WHERE user_id = ?", t2.id()), "set-up: no group removal");
        assertEquals(1, count("SELECT count(*) FROM group_members WHERE user_id = ? AND spouse", r3.id()), "set-up: no spouse group");
        rows("INSERT INTO achievements (user_id, key, earned_at) VALUES (?, 'first-good-deed', now()) RETURNING user_id", t1.id());
        rows("INSERT INTO achievements (user_id, key, earned_at) VALUES (?, 'first-good-deed', now()) RETURNING user_id", r1.id());

        Browser.Response r = remove(local());
        assertEquals(200, r.status(), r.body());

        assertEquals(1, groupCount(owned), "a group with real members was deleted");
        assertEquals(r2.id(), ((Number) rows("SELECT owner_id FROM groups WHERE id = ?", owned).get(0).get("owner_id")).longValue(),
                "the earliest-joined real member did not take over");
        assertEquals(List.of(r1.id(), r2.id()).stream().sorted().toList(), members(owned));
        assertEquals(0, groupCount(testOnly), "a group of only test people was kept");
        assertEquals(410, r1.http().get("/api/invitations/" + token(testOnlyLink)).status(), "the deleted group's link still works");
        assertEquals(1, groupCount(real));
        assertEquals(List.of(r1.id(), r3.id()).stream().sorted().toList(), members(real));
        assertEquals(0, count("SELECT count(*) FROM group_members WHERE user_id = ? AND spouse", r3.id()), "the spouse group did not end");
        assertNull(Json.object(r3.http().get("/api/spouse").body()).get("partner"));
        String dev = "SELECT id FROM users WHERE facebook_id LIKE 'dev:%'";
        assertEquals(0, count("SELECT count(*) FROM group_invitations WHERE inviter_id IN (" + dev + ") OR invited_id IN (" + dev + ")"));
        assertEquals(0, count("SELECT count(*) FROM group_removals WHERE user_id IN (" + dev + ")"));
        assertEquals(0, count("SELECT count(*) FROM group_dismissed_suggestions WHERE user_id IN (" + dev + ") OR dismissed_id IN (" + dev + ")"));
        assertEquals(0, count("SELECT count(*) FROM spouse_proposals WHERE proposer_id IN (" + dev + ") OR partner_id IN (" + dev + ")"));
        assertEquals(0, count("SELECT count(*) FROM group_invitations WHERE invited_id = ?", r3.id()));
        assertEquals(0, count("SELECT count(*) FROM spouse_proposals WHERE proposer_id = ?", r1.id()));
        assertEquals(0, count("SELECT count(*) FROM group_dismissed_suggestions WHERE user_id = ?", r1.id()));
        assertEquals(0, count("SELECT count(*) FROM group_removals WHERE group_id = ?", real));
        assertEquals(0, count("SELECT count(*) FROM achievements WHERE user_id = ?", t1.id()), "a test person's achievement was kept");
        assertEquals(1, count("SELECT count(*) FROM achievements WHERE user_id = ?", r1.id()), "a real person's achievement was removed");
    }
}
