package deedleague.friends;

import org.springframework.stereotype.Service;

/** Deed invitations, as the deeds component uses them. */
@Service
public class DeedInvitations {

    private final Invitations invitations;

    public DeedInvitations(Invitations invitations) {
        this.invitations = invitations;
    }

    /** Makes a deed invitation for {@code deedId} from {@code inviterId}, and returns its token. */
    // @spec FRND-DINV-001
    public String invite(long deedId, long inviterId) {
        return invitations.deedInvitation(deedId, inviterId);
    }

    /** Cancels the deed invitation for {@code deedId}, if there is one: called when the deed is withdrawn. */
    // @spec FRND-DINV-003
    public void cancel(long deedId) {
        invitations.cancelDeedInvitations(deedId);
    }
}
