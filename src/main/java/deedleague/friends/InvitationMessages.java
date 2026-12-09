package deedleague.friends;

import deedleague.webclient.Branding;
import org.springframework.stereotype.Component;

/**
 * The wording of invitations: the link preview's title and the shared message. People are named by
 * display name, never by pronoun; the app is named by the brand name.
 */
// @spec FRND-MSG-001, FRND-MSG-002, FRND-MSG-003, GRP-LINK-010
@Component
public class InvitationMessages {

    /** A preview title and message. */
    public record Message(String title, String message) {
    }

    private final Branding branding;

    public InvitationMessages(Branding branding) {
        this.branding = branding;
    }

    public Message personal(String inviter) {
        return new Message(inviter + " wants to keep score of good deeds with you",
                "Join " + inviter + " on " + branding.name() + ", where the favours friends do for each other earn points.");
    }

    public Message group(String owner, String group) {
        return new Message(owner + " invites you to join " + group,
                "Join " + group + " on " + branding.name() + " and see who does the most for each other.");
    }

    public Message deed(String inviter, InvitedDeeds.Summary deed) {
        int points = deed.points();
        if (deed.inviterDidIt()) {
            return new Message(inviter + " did you a good deed worth " + points + " points",
                    inviter + " has logged a good deed for you on " + branding.name()
                            + ". Join to confirm it, or haggle over the points, and start keeping score.");
        }
        return new Message(inviter + " wants to thank you with " + points + " points",
                inviter + " has given you " + points + " points on " + branding.name()
                        + " for a good deed you did. Join to claim them and start keeping score.");
    }
}
