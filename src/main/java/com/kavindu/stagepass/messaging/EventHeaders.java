package com.kavindu.stagepass.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;

/** Kafka record headers every outbox event carries. The record key is the aggregate id (order ref). */
public final class EventHeaders {

    /** outbox_events.id — unique per event, used by consumers to skip redeliveries */
    public static final String EVENT_ID = "eventId";
    /** "booking.confirmed", ... */
    public static final String EVENT_TYPE = "eventType";

    private EventHeaders() {
    }

    public static String read(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
