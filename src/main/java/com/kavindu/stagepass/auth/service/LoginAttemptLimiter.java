package com.kavindu.stagepass.auth.service;

import com.kavindu.stagepass.auth.config.AuthProperties;
import com.kavindu.stagepass.common.exception.TooManyAttemptsException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * Slows down password guessing: after N failed logins for an email, that email is blocked
 * for the rest of the window. A counter in Redis (INCR + TTL), shared by all app instances.
 */
@Component
@RequiredArgsConstructor
public class LoginAttemptLimiter {

    private final StringRedisTemplate redis;
    private final AuthProperties properties;

    public void checkAllowed(String email) {
        String value = redis.opsForValue().get(key(email));
        if (value != null && Integer.parseInt(value) >= properties.loginMaxFailures()) {
            Long ttl = redis.getExpire(key(email));
            Duration retryAfter = ttl == null || ttl < 0 ? properties.loginFailureWindow() : Duration.ofSeconds(ttl);
            throw new TooManyAttemptsException("Too many failed sign-in attempts. Try again in "
                    + Math.max(1, retryAfter.toMinutes()) + " minute(s).", retryAfter);
        }
    }

    public void recordFailure(String email) {
        Long count = redis.opsForValue().increment(key(email));
        if (count != null && count == 1) {
            redis.expire(key(email), properties.loginFailureWindow());   // window starts at the first failure
        }
    }

    public void reset(String email) {
        redis.delete(key(email));
    }

    private static String key(String email) {
        return "stagepass:login-fail:" + email.trim().toLowerCase(Locale.ROOT);
    }
}
