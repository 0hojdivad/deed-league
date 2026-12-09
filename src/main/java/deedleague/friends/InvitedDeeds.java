package deedleague.friends;

import java.util.Optional;

/**
 * What the friends component needs from the deeds component for deed invitations: a deed's summary
 * for the invitation, and handing the deed over to the person who accepted the invitation.
 * Implemented by the deeds component. Design: docs/intent/friends/friends-design.md
 */
public interface InvitedDeeds {

    /** What an invitation shows about its deed. */
    record Summary(boolean inviterDidIt, int points, String description) {
    }

    /** The deed's summary, or empty if there is no such deed. */
    Optional<Summary> summary(long deedId);

    /** Makes {@code userId} the deed's other person, with the deed pending with them. */
    void handOver(long deedId, long userId);
}
