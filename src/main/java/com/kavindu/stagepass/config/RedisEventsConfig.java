package com.kavindu.stagepass.config;

import com.kavindu.stagepass.seat.live.SeatEventListener;
import com.kavindu.stagepass.seat.live.SeatEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.util.List;

@Slf4j
@Configuration
public class RedisEventsConfig {

    @Bean
    public RedisMessageListenerContainer setEventsContainer(
            RedisConnectionFactory redisConnectionFactory,
            SeatEventListener listener,
            @Value("${app.redis.configure-keyspace-events:true}") boolean configureKeyspaceEvents
    ) {
        if (configureKeyspaceEvents) {
            enableExpireEvents(redisConnectionFactory);
        }

        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redisConnectionFactory);
        container.addMessageListener(listener, List.of(
                new ChannelTopic(SeatEventPublisher.CHANNEL),
                new PatternTopic("_keyevent@*_:expired")
        ));
        return container;
    }

    private static void enableExpireEvents(RedisConnectionFactory redisConnectionFactory) {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            connection.serverCommands().setConfig("notify-keyspace-events", "Ex");
            log.info("Redis keyspace expiry events enabled (notify-keyspace-events=Ex)");

        } catch (RuntimeException e) {
            log.warn("Could not enable Redis expiry events: {}. Expired holds will show up on the next re-sync instead.",
                    e.getMessage());
        }
    }

}
