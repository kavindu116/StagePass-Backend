package com.kavindu.stagepass.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** app.outbox.relay.* */
@ConfigurationProperties(prefix = "app.outbox.relay")
public record OutboxRelayProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("50") int batchSize,
        @DefaultValue("10000") long sendTimeoutMs,
        @DefaultValue("30000") long maxBackoffMs
) {
}
