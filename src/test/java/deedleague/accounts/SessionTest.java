package deedleague.accounts;

import deedleague.DeedLeagueApplication;
import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.support.CronExpression;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sessions: storage, lifetime, cookie and clean-up. The session cookie is Spring Session's `SESSION`. */
class SessionTest extends AppTest {

    static final long THIRTY_DAYS_SECONDS = 30L * 24 * 60 * 60;

    /** The Spring Session row ID for the browser's session cookie (the cookie holds it Base64-encoded). */
    private static String sessionId(Browser b) {
        String cookie = b.cookie("SESSION").orElseThrow(() -> new AssertionError("no SESSION cookie"));
        return new String(Base64.getDecoder().decode(cookie), StandardCharsets.UTF_8);
    }

    private static Map<String, String> attributes(String setCookie) {
        Map<String, String> a = new HashMap<>();
        for (String part : setCookie.split(";")) {
            String[] kv = part.strip().split("=", 2);
            a.put(kv[0].toLowerCase(), kv.length > 1 ? kv[1] : "");
        }
        return a;
    }

    private static void assertSessionCookie(String setCookie) {
        Map<String, String> a = attributes(setCookie);
        assertTrue(a.containsKey("httponly"), "not HttpOnly: " + setCookie);
        assertTrue(a.containsKey("secure"), "not Secure: " + setCookie);
        assertEquals("lax", a.getOrDefault("samesite", "").toLowerCase(), "SameSite: " + setCookie);
        assertEquals("/", a.get("path"), "Path: " + setCookie);
        assertEquals(String.valueOf(THIRTY_DAYS_SECONDS), a.get("max-age"), "Max-Age: " + setCookie);
    }

    // @spec ACCT-SESS-001
    @Test
    void sessionsAreStoredInPostgresByFlywayCreatedTables() {
        Browser b = browser();
        signedIn(b, newPerson("Stored Session"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM spring_session WHERE session_id = ?", Integer.class, sessionId(b)));
        assertEquals("never", environment.getProperty("spring.session.jdbc.initialize-schema"),
                "Spring Session must not create its own tables");
        Integer created = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success AND lower(description) LIKE '%session%'", Integer.class);
        assertTrue(created > 0, "no Flyway migration creates the session tables");
    }

    // @spec ACCT-SESS-002
    @Test
    void sessionEndsThirtyDaysAfterLastRequest() {
        Browser b = browser();
        signedIn(b, newPerson("Long Session"));
        b.get("/api/me");
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT max_inactive_interval, last_access_time, expiry_time FROM spring_session WHERE session_id = ?", sessionId(b));
        assertEquals((int) THIRTY_DAYS_SECONDS, ((Number) row.get("max_inactive_interval")).intValue());
        long lifetime = ((Number) row.get("expiry_time")).longValue() - ((Number) row.get("last_access_time")).longValue();
        assertEquals(THIRTY_DAYS_SECONDS * 1000, lifetime);
    }

    // @spec ACCT-SESS-003
    @Test
    void sessionCookieAttributesAtSignIn() {
        Browser.Response r = signIn(browser(), newPerson("Cookie Checker"));
        assertSessionCookie(r.setCookie("SESSION").orElseThrow(() -> new AssertionError("sign-in set no session cookie")));
    }

    // @spec ACCT-SESS-005
    @Test
    void sessionsSurviveARestart() {
        Browser b = browser();
        FakeFacebook.Person p = newPerson("Survivor");
        signedIn(b, p);
        Map<String, Object> props = new HashMap<>(AppTest.properties());
        props.put("server.port", "0");
        try (ConfigurableApplicationContext restarted = new SpringApplicationBuilder(DeedLeagueApplication.class).properties(props).run()) {
            String port = restarted.getEnvironment().getRequiredProperty("local.server.port");
            Browser other = new Browser("http://localhost:" + port);
            b.cookies().forEach(other::setCookie);
            Browser.Response me = other.get("/api/me");
            assertEquals(200, me.status(), "session not valid on the restarted application");
            assertTrue(me.body().contains("Survivor"));
        }
    }

    // @spec ACCT-SESS-006
    @Test
    void sessionOfADeletedUserEnds() {
        Browser b = browser();
        FakeFacebook.Person p = newPerson("Soon Gone");
        signedIn(b, p);
        String id = sessionId(b);
        jdbc.update("DELETE FROM users WHERE facebook_id = ?", p.id());
        Browser.Response me = b.get("/api/me");
        assertEquals(401, me.status(), "deleted user still signed in");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM spring_session WHERE session_id = ?", Integer.class, id),
                "session of a deleted user not ended");
    }

    // @spec ACCT-SESS-007
    @Test
    void endedSessionsAreCleanedUpAtLeastHourly() {
        String cron = environment.getProperty("spring.session.jdbc.cleanup-cron", "0 * * * * *");
        CronExpression expression = CronExpression.parse(cron);
        LocalDateTime t = LocalDateTime.of(2026, 1, 1, 0, 0);
        LocalDateTime end = t.plusDays(2);
        while (t.isBefore(end)) {
            LocalDateTime next = expression.next(t);
            assertNotNull(next, "clean-up never runs: " + cron);
            assertTrue(Duration.between(t, next).compareTo(Duration.ofHours(1)) <= 0, "clean-up gap over an hour: " + cron);
            t = next;
        }
    }

    // @spec ACCT-SESS-008
    @Test
    void signedInApiResponsesRenewTheCookie() {
        Browser b = browser();
        signedIn(b, newPerson("Daily User"));
        Browser.Response me = b.get("/api/me");
        assertSessionCookie(me.setCookie("SESSION").orElseThrow(() -> new AssertionError("/api/me did not re-send the session cookie")));
    }
}
