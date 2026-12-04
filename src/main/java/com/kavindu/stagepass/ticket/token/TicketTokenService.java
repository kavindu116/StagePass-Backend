package com.kavindu.stagepass.ticket.token;

import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.ticket.TicketProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * The text inside every ticket QR: a JWT signed with HS256.
 *
 *   header  {"alg":"HS256"}
 *   payload {"iss":"stagepass","jti":"<ticket code>","sub":"<ticket id>","show":12,"seat":"C7","exp":...}
 *
 * Why sign it instead of printing the bare UUID?
 *  - A scanner can reject forged/edited QR codes instantly, even before (or without) a DB lookup.
 *  - The QR carries the show + seat, so a gate scanner can say "wrong show" right away.
 *  - exp ends validity the day after the show.
 * Re-use is still stopped by the database: check-in flips the ticket to USED under a row lock.
 *
 * No "iat" claim on purpose: the same ticket always gives the same token, so the QR in the email,
 * the PDF and the website are identical.
 */
@Service
public class TicketTokenService {

    static final String ISSUER = "stagepass";
    private static final int MIN_SECRET_BYTES = 32;   // HS256 needs a 256-bit key

    private final SecretKey key;

    public TicketTokenService(TicketProperties properties) {
        String secret = properties.signingSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("app.tickets.signing-secret (TICKET_SIGNING_SECRET) must be at least "
                    + MIN_SECRET_BYTES + " characters. Generate one with: openssl rand -base64 48");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String issue(TicketClaims ticket, Instant validUntil) {
        return Jwts.builder()
                .issuer(ISSUER)
                .id(ticket.code().toString())
                .subject(ticket.ticketId().toString())
                .claim("show", ticket.showId())
                .claim("seat", ticket.seat())
                .expiration(Date.from(validUntil))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /** @throws InvalidSignatureException for anything that isn't a genuine, unexpired Stagepass ticket */
    public TicketClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidSignatureException("Empty ticket code");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(ISSUER)
                    .build()
                    .parseSignedClaims(token.trim())
                    .getPayload();
            return new TicketClaims(
                    Long.valueOf(claims.getSubject()),
                    UUID.fromString(claims.getId()),
                    ((Number) claims.get("show")).longValue(),
                    claims.get("seat", String.class));
        } catch (ExpiredJwtException e) {
            throw new InvalidSignatureException("This ticket has expired");
        } catch (JwtException | IllegalArgumentException | ClassCastException | NullPointerException e) {
            throw new InvalidSignatureException("This QR code is not a valid Stagepass ticket");
        }
    }
}
