package deedleague.friends;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The deeds side of deed invitations until the deeds component exists: there are no deeds, so no
 * deed invitation can be made or accepted. The deeds component's own {@link InvitedDeeds} replaces it.
 */
@Component
public class NoInvitedDeeds implements InvitedDeeds {

    @Override
    public Optional<Summary> summary(long deedId) {
        return Optional.empty();
    }

    @Override
    public void handOver(long deedId, long userId) {
        throw new IllegalStateException("there are no deeds yet");
    }
}
