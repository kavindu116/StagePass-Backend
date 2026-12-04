package com.kavindu.stagepass.auth.service;

import com.kavindu.stagepass.auth.config.AuthProperties;
import com.kavindu.stagepass.auth.repository.RefreshTokenRepository;
import com.kavindu.stagepass.common.exception.AuthenticationFailedException;
import com.kavindu.stagepass.common.exception.ConflictException;
import com.kavindu.stagepass.entity.RefreshToken;
import com.kavindu.stagepass.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Refresh tokens with rotation + reuse detection.
 *
 *   login            -> token A (new family F)
 *   refresh(A)       -> A revoked, token B issued in F
 *   refresh(A) again -> A was already used: someone copied it -> every token in F revoked -> both
 *                       the attacker and the real user must sign in again
 *
 * Exception: if A was rotated a few seconds ago (two requests refreshing at once) we answer 409
 * without revoking the family.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository repository;
    private final AuthProperties properties;

    /** Starts a new family (a fresh sign-in). */
    @Transactional
    public Issued startSession(User user, String userAgent) {
        return issue(user, UUID.randomUUID(), userAgent);
    }

    /**
     * Swaps a valid refresh token for a new one. noRollbackFor: when reuse is detected the family
     * revocation must be committed even though we answer with an error.
     */
    @Transactional(noRollbackFor = {AuthenticationFailedException.class, ConflictException.class})
    public Rotated rotate(String rawToken, String userAgent) {
        RefreshToken current = repository.lockByHash(hash(rawToken)).orElseThrow(RefreshTokenService::invalid);
        Instant now = Instant.now();

        if (current.getRevokedAt() != null) {
            boolean justRotated = current.getReplacedById() != null
                    && current.getRevokedAt().isAfter(now.minus(properties.refreshReuseGrace()));
            if (justRotated) {
                // benign race (parallel requests refreshed at once): 409 tells the caller "keep your
                // session, the other request already got the new tokens" - nothing is revoked
                throw new ConflictException("This session was just refreshed by another request");
            }
            int revoked = repository.revokeFamily(current.getFamilyId(), now);
            log.warn("Refresh token reuse detected for user {} (family {}) - revoked {} token(s)",
                    current.getUser().getId(), current.getFamilyId(), revoked);
            throw invalid();
        }
        if (!current.getExpiresAt().isAfter(now)) {
            throw invalid();
        }
        User user = current.getUser();
        if (!user.isEnabled()) {
            repository.revokeFamily(current.getFamilyId(), now);
            throw invalid();
        }

        Issued next = issue(user, current.getFamilyId(), userAgent);
        current.setRevokedAt(now);
        current.setReplacedById(next.entity().getId());
        return new Rotated(user, next);
    }

    /** Sign out: ends this sign-in on all tabs (the whole family). Unknown tokens are ignored. */
    @Transactional
    public void revoke(String rawToken) {
        repository.findByTokenHash(hash(rawToken))
                .ifPresent(t -> repository.revokeFamily(t.getFamilyId(), Instant.now()));
    }

    private Issued issue(User user, UUID familyId, String userAgent) {
        byte[] bytes = new byte[32];                                   // 256 bits of randomness
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        RefreshToken saved = repository.save(RefreshToken.builder()
                .user(user)
                .tokenHash(hash(raw))
                .familyId(familyId)
                .expiresAt(Instant.now().plus(properties.refreshTokenTtl()))
                .userAgent(userAgent == null ? null : userAgent.substring(0, Math.min(255, userAgent.length())))
                .build());
        return new Issued(raw, saved);
    }

    private static AuthenticationFailedException invalid() {
        return new AuthenticationFailedException("Your session has expired. Please sign in again.");
    }

    /** SHA-256 is enough here (not bcrypt): the token is 256 random bits, so it can't be brute-forced. */
    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Issued(String raw, RefreshToken entity) {
        public Instant expiresAt() {
            return entity.getExpiresAt();
        }
    }

    public record Rotated(User user, Issued token) {
    }
}
