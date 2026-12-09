package deedleague.friends;

import java.util.Optional;

/**
 * What the friends component needs from the groups component for group links: the group a link
 * belongs to, whether a person was removed from it, and adding a person to it. Implemented by the
 * groups component. Design: docs/intent/groups/groups-design.md § The invite link
 */
public interface GroupLinks {

    /** A friends group, with its current owner. */
    record LinkedGroup(long id, String name, long ownerId) {
    }

    /** The friends group, or empty if it no longer exists. */
    Optional<LinkedGroup> group(long groupId);

    /** Whether {@code userId} was removed from the group and has not rejoined since. */
    boolean removed(long groupId, long userId);

    /**
     * Adds {@code userId} to the group, or refuses with the groups component's problem
     * ({@code already_member}, {@code too_many_groups}, {@code group_full}). Call inside a transaction.
     */
    void join(long groupId, long userId);
}
