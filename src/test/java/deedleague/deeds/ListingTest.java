package deedleague.deeds;

import deedleague.support.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GET /api/deeds: which list each deed is in, and who sees what. */
class ListingTest extends DeedTest {

    private static List<Long> ids(Member m, String which) {
        return list(m, which).stream().map(d -> Json.id(d.get("id"))).toList();
    }

    // @spec DEED-LIST-001
    @Test
    void deedsAreSortedIntoTheThreeLists() {
        Member[] p = friends("Lister", "Listed");
        long waitingOnThem = id(record(p[0], p[1], true, 1, "Waiting on them"));
        long waitingOnMe = id(record(p[1], p[0], true, 1, "Waiting on me"));
        long confirmed = id(record(p[0], p[1], true, 1, "Confirmed"));
        act(p[1], confirmed, "confirm");
        long theyAskRemoval = id(record(p[0], p[1], true, 1, "They ask removal"));
        act(p[1], theyAskRemoval, "confirm");
        act(p[1], theyAskRemoval, "removal");
        long iAskRemoval = id(record(p[0], p[1], true, 1, "I ask removal"));
        act(p[1], iAskRemoval, "confirm");
        act(p[0], iAskRemoval, "removal");
        long invitee = deedInvitation(p[0], true, 1, "Waiting on an invitee").deedId();

        assertEquals(List.of(waitingOnMe, theyAskRemoval).stream().sorted().toList(), ids(p[0], "waitingOnMe").stream().sorted().toList());
        assertEquals(List.of(waitingOnThem, iAskRemoval, invitee).stream().sorted().toList(), ids(p[0], "waitingOnThem").stream().sorted().toList());
        assertEquals(List.of(confirmed), ids(p[0], "history"));
    }

    // @spec DEED-LIST-001
    @Test
    void historyIsMostRecentlyChangedFirstAndAtMostOneHundred() {
        Member[] p = friends("Historian", "Historic");
        long older = id(record(p[0], p[1], true, 1, "Older"));
        long newer = id(record(p[0], p[1], true, 1, "Newer"));
        act(p[1], newer, "confirm");
        act(p[1], older, "decline");
        assertEquals(List.of(older, newer), ids(p[0], "history").subList(0, 2));

        for (int batch = 0; batch < 6; batch++) {
            for (int i = 0; i < 20; i++) {
                act(p[1], id(record(p[0], p[1], true, 1, "Bulk " + batch + "-" + i)), "confirm");
            }
        }
        assertEquals(100, ids(p[0], "history").size());
    }

    // @spec DEED-LIST-002
    @Test
    void deedsAreOnlyShownToTheirTwoPeople() {
        Member[] p = friends("Private One", "Private Two");
        Member mutual = member("Mutual Friend");
        befriend(mutual, p[0]);
        befriend(mutual, p[1]);
        long d = id(record(p[0], p[1], true, 1, "Between us"));
        Map<String, Object> all = deeds(mutual);
        for (String which : List.of("waitingOnMe", "waitingOnThem", "history")) {
            assertFalse(Json.array(all.get(which)).stream().anyMatch(x -> Json.id(x.get("id")) == d));
        }
    }

    // @spec DEED-LIST-003
    @Test
    void inviteeDetailsOnlyForTheCreator() {
        Member creator = member("Invitee Lister");
        Member joiner = member("Invitee Joiner");
        InvitedDeed d = deedInvitation(creator, true, 1, "Invited");
        Map<String, Object> mine = seen(creator, d.deedId());
        assertEquals("Someone New", mine.get("inviteeName"));
        assertTrue(mine.get("inviteLink") != null);
        // Once joined, the joiner never sees the creator's name for them, nor the link.
        befriend(creator, joiner);
        joiner.http().sendWithCsrf("POST", "/api/invitations/" + d.token() + "/accept", null);
        Map<String, Object> theirs = seen(joiner, d.deedId());
        assertNull(theirs.get("inviteeName"));
        assertNull(theirs.get("inviteLink"));
    }
}
