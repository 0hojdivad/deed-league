package deedleague.support;

import deedleague.friends.InvitedDeeds;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A stand-in for the deeds component, as the friends component sees it through
 * {@link InvitedDeeds}: deeds tests can make, and the hand-overs friends performs.
 */
public final class FakeDeeds implements InvitedDeeds {

    /** A deed handed over to the person who accepted its invitation. */
    public record HandOver(long deedId, long userId) {
    }

    private static final AtomicLong NEXT_ID = new AtomicLong(900_000);

    private final Map<Long, Summary> deeds = new ConcurrentHashMap<>();
    private final List<HandOver> handOvers = new CopyOnWriteArrayList<>();

    /** Makes a deed the friends component can invite someone to, and returns its ID. */
    public long deed(boolean inviterDidIt, int points, String description) {
        long id = NEXT_ID.incrementAndGet();
        deeds.put(id, new Summary(inviterDidIt, points, description));
        return id;
    }

    public List<HandOver> handOvers() {
        return List.copyOf(handOvers);
    }

    @Override
    public Optional<Summary> summary(long deedId) {
        return Optional.ofNullable(deeds.get(deedId));
    }

    @Override
    public void handOver(long deedId, long userId) {
        handOvers.add(new HandOver(deedId, userId));
    }

    /** Puts the fake in place of the real deeds component for every application test. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {
        @Bean
        @Primary
        FakeDeeds fakeDeeds() {
            return new FakeDeeds();
        }
    }
}
