package deedleague.friends;

/** Published when a deed invitation has expired unanswered; the deeds component listens. */
// @spec FRND-DINV-006
public record DeedInvitationExpired(long deedId) {
}
