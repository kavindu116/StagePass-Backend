package com.kavindu.stagepass.seat.hold;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Seat holds live ONLY in Redis (never in Postgres):
 *
 *   stagepass:seat:{showId}:{showSeatId}  ->  holdId            (TTL = hold time)
 *   stagepass:hold:{holdId}               ->  "showId:1,2,3"    (TTL = hold time)
 *
 * The showId is part of the seat key so that when Redis expires a key on its own,
 * the "expired" notification (which only carries the key name) tells us which show to update.
 */
@Component
public class SeatHoldStore {

    public static final String SEAT_KEY_PREFIX = "stagepass:seat:";
    private static final String HOLD_KEY_PREFIX = "stagepass:hold:";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> holdScript;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> releaseScript;

    public SeatHoldStore(StringRedisTemplate redis) {
        this.redis = redis;
        this.holdScript = script("scripts/hold_seats.lua", Long.class);
        this.releaseScript = script("scripts/release_hold.lua", List.class);
    }

    /**
     * Tries to hold every seat for {@code ttl}. All-or-nothing.
     *
     * @return empty if the hold succeeded, otherwise the id of a seat someone else already holds
     */
    public Optional<Long> tryHold(Long showId, List<Long> seatIds, String holdId, Duration ttl) {
        List<String> keys = keys(holdId, showId, seatIds);
        String payload = showId + ":" + seatIds.stream().map(String::valueOf).collect(Collectors.joining(","));

        Long result = redis.execute(holdScript, keys, holdId, String.valueOf(ttl.toMillis()), payload);

        if (result == null || result == 0L) {
            return Optional.empty();
        }
        return Optional.of(seatIds.get(result.intValue() - 1));
    }

    /** Which of these seats of a show are currently held by anyone. One MGET round-trip. */
    public Set<Long> heldAmong(Long showId, Collection<Long> seatIds) {
        if (seatIds.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = new ArrayList<>(seatIds);
        List<String> values = redis.opsForValue().multiGet(ids.stream().map(id -> seatKey(showId, id)).toList());

        Set<Long> held = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            if (values != null && values.get(i) != null) {
                held.add(ids.get(i));
            }
        }
        return held;
    }

    /** The hold, or empty if it never existed or has expired. */
    public Optional<Hold> find(String holdId) {
        String payload = redis.opsForValue().get(HOLD_KEY_PREFIX + holdId);
        Long ttlMillis = redis.getExpire(HOLD_KEY_PREFIX + holdId, TimeUnit.MILLISECONDS);
        if (payload == null || ttlMillis == null || ttlMillis <= 0) {
            return Optional.empty();
        }
        String[] parts = payload.split(":", 2);
        List<Long> seatIds = Arrays.stream(parts[1].split(",")).map(Long::valueOf).toList();
        return Optional.of(new Hold(holdId, Long.valueOf(parts[0]), seatIds, Duration.ofMillis(ttlMillis)));
    }

    /** Releases the seats that still belong to this hold and returns their ids. */
    @SuppressWarnings("unchecked")
    public List<Long> release(Hold hold) {
        List<String> releasedKeys = redis.execute(releaseScript, keys(hold.holdId(), hold.showId(), hold.seatIds()), hold.holdId());
        if (releasedKeys == null) {
            return List.of();
        }
        return releasedKeys.stream().map(k -> parseSeatKey(k).seatId()).toList();
    }

    public record Hold(String holdId, Long showId, List<Long> seatIds, Duration remaining) {
    }

    public record SeatKey(Long showId, Long seatId) {
    }

    /** "stagepass:seat:3:621" -> (3, 621). Returns null for any other key. */
    public static SeatKey parseSeatKey(String key) {
        if (key == null || !key.startsWith(SEAT_KEY_PREFIX)) {
            return null;
        }
        String[] parts = key.substring(SEAT_KEY_PREFIX.length()).split(":");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new SeatKey(Long.valueOf(parts[0]), Long.valueOf(parts[1]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String seatKey(Long showId, Long seatId) {
        return SEAT_KEY_PREFIX + showId + ":" + seatId;
    }

    private static List<String> keys(String holdId, Long showId, List<Long> seatIds) {
        List<String> keys = new ArrayList<>(seatIds.size() + 1);
        keys.add(HOLD_KEY_PREFIX + holdId);
        seatIds.forEach(id -> keys.add(seatKey(showId, id)));
        return keys;
    }

    private static <T> DefaultRedisScript<T> script(String path, Class<T> resultType) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            // Fail fast at startup instead of on the first booking
            throw new IllegalStateException("Redis script not found on classpath: " + path);
        }
        DefaultRedisScript<T> script = new DefaultRedisScript<>();
        script.setScriptSource(new ResourceScriptSource(resource));
        script.setResultType(resultType);
        return script;
    }
}
