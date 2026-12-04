package com.kavindu.stagepass.seat.live;

import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * End-to-end through a REAL Redis: hold/release messages go over pub/sub, and when Redis
 * expires a held seat on its own, the expiry event turns into "this seat is AVAILABLE".
 * Needs Docker running.
 */
@Testcontainers
class SeatLiveEventsTest {

    @Container
    static GenericContainer<?> redisContainer =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    static LettuceConnectionFactory connectionFactory;
    static RedisMessageListenerContainer listenerContainer;
    static SeatStreamRegistry registry = mock(SeatStreamRegistry.class);
    static SeatHoldStore store;
    static SeatEventPublisher publisher;

    @BeforeAll
    static void start() throws InterruptedException {
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(redisContainer.getHost(), redisContainer.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
        try (var connection = connectionFactory.getConnection()) {
            connection.serverCommands().setConfig("notify-keyspace-events", "Ex");
        }

        StringRedisTemplate redis = new StringRedisTemplate(connectionFactory);
        store = new SeatHoldStore(redis);
        publisher = new SeatEventPublisher(redis);

        listenerContainer = new RedisMessageListenerContainer();
        listenerContainer.setConnectionFactory(connectionFactory);
        listenerContainer.addMessageListener(new SeatEventListener(registry), List.of(
                new ChannelTopic(SeatEventPublisher.CHANNEL),
                new PatternTopic("__keyevent@*__:expired")));
        listenerContainer.afterPropertiesSet();
        listenerContainer.start();
        Thread.sleep(300); // let the subscription settle
    }

    @AfterAll
    static void stop() throws Exception {
        listenerContainer.destroy();
        connectionFactory.destroy();
    }

    @BeforeEach
    void resetMock() {
        reset(registry);
    }

    @Test
    void holdAndRelease_reachTheBrowsersViaPubSub() {
        publisher.held(1L, List.of(5L, 6L));
        verify(registry, timeout(2000)).broadcast(new SeatUpdate(1L, SeatState.HELD, List.of(5L, 6L)));

        publisher.released(1L, List.of(5L));
        verify(registry, timeout(2000)).broadcast(new SeatUpdate(1L, SeatState.AVAILABLE, List.of(5L)));
    }

    @Test
    void expiredHold_isBroadcastAsAvailable_withoutAnyCleanupJob() {
        store.tryHold(3L, List.of(9L), "short-hold", Duration.ofMillis(300));

        // Redis deletes the key after 300 ms and tells us; we turn that into a seat update
        verify(registry, timeout(5000)).broadcast(new SeatUpdate(3L, SeatState.AVAILABLE, List.of(9L)));
    }

    @Test
    void emptyUpdates_areNotPublished() {
        publisher.released(1L, List.of());
        verify(registry, after(500).never()).broadcast(any());
    }
}
