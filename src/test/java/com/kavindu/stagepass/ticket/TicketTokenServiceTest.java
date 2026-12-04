package com.kavindu.stagepass.ticket;

import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.ticket.token.TicketClaims;
import com.kavindu.stagepass.ticket.token.TicketTokenService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TicketTokenServiceTest {

    private static final String SECRET = "test-ticket-signing-key-0123456789-abcdef";
    private final TicketTokenService tokens = new TicketTokenService(new TicketProperties(SECRET));
    private final TicketClaims ticket = new TicketClaims(42L, UUID.randomUUID(), 7L, "C7");
    private final Instant tomorrow = Instant.now().plus(Duration.ofDays(1));

    @Test
    void issuedToken_verifiesBackToTheSameClaims() {
        assertThat(tokens.verify(tokens.issue(ticket, tomorrow))).isEqualTo(ticket);
    }

    @Test
    void sameTicket_alwaysGivesTheSameToken() {
        // email, PDF and website must show an identical QR
        assertThat(tokens.issue(ticket, tomorrow)).isEqualTo(tokens.issue(ticket, tomorrow));
    }

    @Test
    void editedPayload_isRejected() {
        String[] parts = tokens.issue(ticket, tomorrow).split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String vip = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.replace("\"C7\"", "\"A1\"").getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> tokens.verify(parts[0] + "." + vip + "." + parts[2]))
                .isInstanceOf(InvalidSignatureException.class);
    }

    @Test
    void tokenSignedWithAnotherKey_isRejected() {
        TicketTokenService attacker = new TicketTokenService(new TicketProperties("attacker-key-attacker-key-attacker-key!!"));
        assertThatThrownBy(() -> tokens.verify(attacker.issue(ticket, tomorrow)))
                .isInstanceOf(InvalidSignatureException.class);
    }

    @Test
    void expiredTicket_isRejected() {
        String old = tokens.issue(ticket, Instant.now().minus(Duration.ofDays(2)));
        assertThatThrownBy(() -> tokens.verify(old))
                .isInstanceOf(InvalidSignatureException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void garbage_isRejected() {
        assertThatThrownBy(() -> tokens.verify("not-a-ticket")).isInstanceOf(InvalidSignatureException.class);
        assertThatThrownBy(() -> tokens.verify("")).isInstanceOf(InvalidSignatureException.class);
    }

    @Test
    void shortSecret_failsAtStartup() {
        assertThatThrownBy(() -> new TicketTokenService(new TicketProperties("too-short")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TICKET_SIGNING_SECRET");
    }
}
