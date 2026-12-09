package deedleague.deeds;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.Json;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Base for deeds API tests: recording deeds and acting on them through the API.
 *
 * <p>Contract: a deed appears as in the deeds design's API section: {@code id}, {@code with}
 * (a user, or null for an invitee), {@code inviteeName}, {@code iDidIt}, {@code description},
 * {@code points}, {@code happenedOn}, {@code status}, {@code waitingOnMe}, {@code changes},
 * {@code iCreatedIt}, {@code removalAskedBy} ({@code "me"}, {@code "them"} or null),
 * {@code inviteLink}.
 */
abstract class DeedTest extends AppTest {

    /** Two people who are friends. */
    protected Member[] friends(String a, String b) {
        Member x = member(a);
        Member y = member(b);
        befriend(x, y);
        return new Member[] {x, y};
    }

    protected static String body(Object with, boolean iDidIt, String description, Object points, Object happenedOn) {
        return "{" + with + ",\"iDidIt\":" + iDidIt + ",\"description\":" + (description == null ? "null" : quote(description))
                + ",\"points\":" + points + ",\"happenedOn\":" + (happenedOn == null ? "null" : quote(happenedOn.toString())) + "}";
    }

    protected static String withFriend(Member friend) {
        return "\"friendId\":" + friend.id();
    }

    protected static Browser.Response post(Member creator, String json) {
        return creator.http().sendWithCsrf("POST", "/api/deeds", json);
    }

    /** Records a deed with a friend and returns it, as the creator sees it. */
    protected static Map<String, Object> record(Member creator, Member friend, boolean iDidIt, int points, String description) {
        Browser.Response r = post(creator, body(withFriend(friend), iDidIt, description, points, today()));
        assertEquals(201, r.status(), "recording a deed: " + r.body());
        return Json.object(r.body());
    }

    protected static long id(Map<String, Object> deed) {
        return Json.id(deed.get("id"));
    }

    protected static Browser.Response act(Member m, long deedId, String action) {
        return m.http().sendWithCsrf("POST", "/api/deeds/" + deedId + "/" + action, null);
    }

    protected static Browser.Response changePoints(Member m, long deedId, Object points) {
        return m.http().sendWithCsrf("POST", "/api/deeds/" + deedId + "/points", "{\"points\":" + points + "}");
    }

    /** The member's deeds: {@code waitingOnMe}, {@code waitingOnThem}, {@code history}. */
    protected static Map<String, Object> deeds(Member m) {
        Browser.Response r = m.http().get("/api/deeds");
        assertEquals(200, r.status(), r.body());
        return Json.object(r.body());
    }

    protected static List<Map<String, Object>> list(Member m, String which) {
        return Json.array(deeds(m).get(which));
    }

    /** The deed as {@code m} sees it, from any of their lists. */
    protected static Map<String, Object> seen(Member m, long deedId) {
        Map<String, Object> all = deeds(m);
        for (String which : List.of("waitingOnMe", "waitingOnThem", "history")) {
            for (Map<String, Object> d : Json.array(all.get(which))) {
                if (Json.id(d.get("id")) == deedId) {
                    return d;
                }
            }
        }
        throw new AssertionError("deed " + deedId + " is not in the lists of " + m.name());
    }

    protected static String error(Browser.Response r) {
        return (String) Json.object(r.body()).get("error");
    }

    protected String status(long deedId) {
        return jdbc.queryForObject("SELECT status FROM deeds WHERE id = ?", String.class, deedId);
    }
}
