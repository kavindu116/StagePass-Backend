package com.kavindu.stagepass.messaging;

import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Slf4j
@Configuration
public class KafkaConfig {

    public static final String DLT_SUFFIX = ".DLT";

    /** Created on startup by Spring's KafkaAdmin if missing. Key = order ref -> one order's events stay in order. */
    @Bean
    public NewTopic bookingsTopic(@Value("${app.kafka.topics.bookings}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    /** Dead-letter topic: events a consumer could not handle even after retries end up here for inspection. */
    @Bean
    public NewTopic bookingsDeadLetterTopic(@Value("${app.kafka.topics.bookings}") String topic) {
        return TopicBuilder.name(topic + DLT_SUFFIX).partitions(1).replicas(1).build();
    }

    /**
     * A failing listener (e.g. SMTP server down) is retried 3 times, 2s apart. After that the record goes to
     * "<topic>.DLT" so it doesn't block the partition forever. Missing data is not worth retrying.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaOperations<?, ?> kafka) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> {
                    // ex is Spring's wrapper ("Listener method ... threw exception"); log the real cause + stack trace
                    Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
                    log.error("Giving up on {} key={} -> dead-letter topic. Cause: {}",
                            record.topic(), record.key(), cause.toString(), cause);
                    return new TopicPartition(record.topic() + DLT_SUFFIX, -1);
                });
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(2_000L, 3L));
        handler.addNotRetryableExceptions(ResourceNotFoundException.class, IllegalArgumentException.class);
        return handler;
    }
}
