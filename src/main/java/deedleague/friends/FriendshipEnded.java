package deedleague.friends;

/**
 * Published, inside the transaction that ends it, when a friendship ends; the deeds component
 * listens. Design: docs/intent/friends/friends-design.md § Dependencies on other components
 */
// @spec FRND-SHIP-006
public record FriendshipEnded(long remover, long removed) {
}
