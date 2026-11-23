package com.kavindu.stagepass.seat.live;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Slf4j
@Component
public class SeatStreamRegistry {
    private static final long STREAM_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();
    private final Map<Long, Set<SseEmitter>> emittersByShow = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long showId) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        Set<SseEmitter> emitters = emittersByShow.computeIfAbsent(showId, id -> new CopyOnWriteArraySet<>());
        emitters.add(emitter);

        Runnable remove = () -> remove(showId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());

        // First message: tells the browser the stream is open (it then re-syncs the full map once).
        send(showId, emitter, SseEmitter.event().name("ready").data("ok"));
        return emitter;
    }

    public void broadcast(SeatUpdate update) {
        Set<SseEmitter> emitters = emittersByShow.get(update.showId());
        if (emitters == null || update.seatIds().isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            send(update.showId(), emitter, SseEmitter.event().name("seats").data(update, MediaType.APPLICATION_JSON));
        }
    }

    /**
     * Every 25 s send an SSE comment line. Keeps proxies/load balancers from closing idle
     * connections and lets us notice browsers that went away (the write fails).
     */
    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        emittersByShow.forEach((showId, emitters) ->
                emitters.forEach(emitter -> send(showId, emitter, SseEmitter.event().comment("ping"))));
    }

    public int connectionCount() {
        return emittersByShow.values().stream().mapToInt(Set::size).sum();
    }

    private void send(Long showId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            // client disconnected — normal, not an error
            remove(showId, emitter);
        }
    }

    private void remove(Long showId, SseEmitter emitter) {
        emittersByShow.computeIfPresent(showId, (id, set) -> {
            set.remove(emitter);
            return set.isEmpty() ? null : set;
        });
    }
}
