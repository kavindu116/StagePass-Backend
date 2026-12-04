package com.kavindu.stagepass.seat.hold;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the core guarantee of the booking system against a REAL Redis (Docker via Testcontainers):
 * no matter how many people click the same seat at the same moment, exactly one gets it.
 *
 * Needs Docker running. No Spring context — just the store and a Redis connection, so it's fast.
 */
@Testcontainers
class SeatHoldStoreConcurrencyTest {

    private static final Duration TTL = Duration.ofMinutes(10);

    @Container
    static GenericContainer<?> redisContainer =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    static LettuceConnectionFactory connectionFactory;
    static StringRedisTemplate redis;
    SeatHoldStore store;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(redisContainer.getHost(), redisContainer.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void cleanRedis() {
        try (var connection = connectionFactory.getConnection()) {
            connection.serverCommands().flushDb();
        }
        store = new SeatHoldStore(redis);
    }

    @RepeatedTest(5)
    void hundredUsersClickTheSameSeat_exactlyOneWins() throws Exception {
        List<Boolean> results = race(100, i -> () ->
                store.tryHold(1L, List.of(42L), UUID.randomUUID().toString(), TTL).isEmpty());

        assertThat(results).filteredOn(won -> won).hasSize(1);
        assertThat(results).filteredOn(won -> !won).hasSize(99);
    }

    @RepeatedTest(5)
    void overlappingMultiSeatHolds_areAllOrNothing() throws Exception {
        // Half the users want seats 1,2,3 — the other half want 3,4,5. Seat 3 is contested.
        List<Boolean> results = race(50, i -> {
            List<Long> seats = i % 2 == 0 ? List.of(1L, 2L, 3L) : List.of(3L, 4L, 5L);
            return () -> store.tryHold(1L, seats, UUID.randomUUID().toString(), TTL).isEmpty();
        });

        assertThat(results).filteredOn(won -> won).hasSize(1);

        // The loser must not have kept ANY of its seats (no half-held orders)
        var held = store.heldAmong(1L, List.of(1L, 2L, 3L, 4L, 5L));
        assertThat(held).satisfiesAnyOf(
                h -> assertThat(h).containsExactlyInAnyOrder(),
                h -> assertThat(h).containsExactlyInAnyOrder());
    }

    @Test
    void conflictReportsWhichSeatWasTaken() {
        store.tryHold(1L, List.of(7L), "first", TTL);

        Optional<Long> conflict = store.tryHold(1L, List.of(6L, 7L, 8L), "second", TTL);

        assertThat(conflict).contains(7L);
        assertThat(store.heldAmong(1L, List.of(6L, 8L))).isEmpty();   // nothing partially held
    }

    @Test
    void releaseOnlyRemovesYourOwnSeats() {
        store.tryHold(1L, List.of(10L, 11L), "mine", TTL);
        var mine = store.find("mine").orElseThrow();
        assertThat(mine.showId()).isEqualTo(1L);
        assertThat(mine.seatIds()).containsExactly(10L, 11L);

        // simulate: my hold expired on seat 11 and someone else took it
        redis.delete("stagepass:seat:1:11");
        store.tryHold(1L, List.of(11L), "theirs", TTL);

        List<Long> released = store.release(mine);

        assertThat(released).containsExactly(10L);                                   // only what was still mine
        assertThat(store.heldAmong(1L, List.of(10L, 11L))).containsExactly(11L);     // theirs survives
        assertThat(store.find("mine")).isEmpty();
    }

    @Test
    void holdsExpireOnTheirOwn() throws InterruptedException {
        store.tryHold(1L, List.of(20L), "short", Duration.ofMillis(300));
        assertThat(store.heldAmong(1L, List.of(20L))).containsExactly(20L);

        Thread.sleep(600);

        assertThat(store.heldAmong(1L, List.of(20L))).isEmpty();
        assertThat(store.find("short")).isEmpty();
        assertThat(store.tryHold(1L, List.of(20L), "next", TTL)).isEmpty();   // free again
    }

    /** Starts all tasks at the same instant (latch) to maximise contention. */
    private static List<Boolean> race(int users, java.util.function.IntFunction<Callable<Boolean>> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch startGun = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < users; i++) {
                Callable<Boolean> attempt = task.apply(i);
                futures.add(pool.submit(() -> {
                    startGun.await();
                    return attempt.call();
                }));
            }
            startGun.countDown();
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
