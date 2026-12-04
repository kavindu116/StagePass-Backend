package com.kavindu.stagepass.ticket;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** app.tickets.* */
@ConfigurationProperties(prefix = "app.tickets")
public record TicketProperties(String signingSecret) {
}
