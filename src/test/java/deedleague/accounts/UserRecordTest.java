package deedleague.accounts;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The users table, as sign-ins create and refresh it. */
class UserRecordTest extends AppTest {

    private Map<String, Object> row(String facebookId) {
        return jdbc.queryForMap("SELECT * FROM users WHERE facebook_id = ?", facebookId);
    }

    private static Instant time(Object value) {
        if (value instanceof java.sql.Timestamp ts) {
            return ts.toInstant();
        }
        return value instanceof OffsetDateTime o ? o.toInstant() : Instant.parse(value.toString());
    }

    // @spec ACCT-USER-001
    @Test
    void firstSignInCreatesTheRecord() {
        FakeFacebook.Person p = newPerson("New Person");
        Instant before = Instant.now().minusSeconds(5);
        signedIn(browser(), p);
        Map<String, Object> r = row(p.id());
        assertEquals("New Person", r.get("display_name"));
        assertEquals(p.pictureUrl(), r.get("picture_url"));
        Instant created = time(r.get("created_at"));
        assertEquals(created, time(r.get("last_signed_in_at")));
        assertTrue(created.isAfter(before) && created.isBefore(Instant.now().plusSeconds(5)), "created_at " + created);
    }

    // @spec ACCT-USER-002
    @Test
    void laterSignInRefreshesTheRecord() throws InterruptedException {
        FakeFacebook.Person first = newPerson("Old Name");
        signedIn(browser(), first);
        Map<String, Object> before = row(first.id());
        Thread.sleep(20);

        FakeFacebook.Person again = new FakeFacebook.Person(first.id(), "New Name", "https://scontent.example/new.jpg");
        signedIn(browser(), again);
        Map<String, Object> after = row(first.id());
        assertEquals(before.get("id"), after.get("id"));
        assertEquals(time(before.get("created_at")), time(after.get("created_at")));
        assertEquals("New Name", after.get("display_name"));
        assertEquals("https://scontent.example/new.jpg", after.get("picture_url"));
        assertTrue(time(after.get("last_signed_in_at")).isAfter(time(before.get("last_signed_in_at"))), "last_signed_in_at not updated");
    }

    // @spec ACCT-USER-003
    @Test
    void simultaneousFirstSignInsCreateOneRecord() throws Exception {
        FakeFacebook.Person p = newPerson("Twin Tapper");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Browser.Response>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Browser b = browser();
                String state = startSignIn(b);
                String code = facebook.codeFor(p);
                tasks.add(() -> b.get("/login/oauth2/code/facebook?code=" + code + "&state=" + state));
            }
            for (Future<Browser.Response> f : pool.invokeAll(tasks)) {
                Browser.Response r = f.get();
                assertFalse(r.location().contains("signin=failed"), "a simultaneous sign-in failed");
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE facebook_id = ?", Integer.class, p.id()));
    }

    // @spec ACCT-USER-004
    @Test
    void missingOrBlankNameBecomesFacebookUser() {
        FakeFacebook.Person noName = new FakeFacebook.Person(newPerson("x").id(), null, null);
        FakeFacebook.Person blank = new FakeFacebook.Person(newPerson("x").id(), "   ", null);
        signedIn(browser(), noName);
        signedIn(browser(), blank);
        assertEquals("Facebook user", row(noName.id()).get("display_name"));
        assertEquals("Facebook user", row(blank.id()).get("display_name"));
    }

    // @spec ACCT-USER-005
    @Test
    void missingPictureIsStoredAsNull() {
        FakeFacebook.Person p = newPerson("Picture Dropper");
        signedIn(browser(), p);
        signedIn(browser(), new FakeFacebook.Person(p.id(), p.name(), null));
        assertNull(row(p.id()).get("picture_url"));
    }

    // @spec ACCT-USER-006
    @Test
    void facebookIdIsRequiredAndUnique() {
        String insert = "INSERT INTO users (facebook_id, display_name, created_at, last_signed_in_at) VALUES (?, 'X', now(), now())";
        String id = newPerson("x").id();
        jdbc.update(insert, id);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(insert, id), "duplicate facebook_id accepted");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(insert, (Object) null), "null facebook_id accepted");
    }

    // @spec ACCT-USER-007
    @Test
    void facebookIdIsNeverSentToTheBrowser() {
        FakeFacebook.Person p = newPerson("Private Id");
        Browser b = browser();
        Browser.Response callback = signIn(b, p);
        assertFalse(callback.body().contains(p.id()));
        Browser.Response me = b.get("/api/me");
        assertEquals(200, me.status());
        assertFalse(me.body().contains(p.id()), "/api/me reveals the Facebook ID: " + me.body());
    }
}
