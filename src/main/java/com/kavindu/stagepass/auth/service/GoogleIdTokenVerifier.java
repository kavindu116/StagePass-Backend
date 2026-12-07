package com.kavindu.stagepass.auth.service;

import com.kavindu.stagepass.auth.config.AuthProperties;
import com.kavindu.stagepass.common.exception.AuthenticationFailedException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Checks a Google "ID token" (the credential the Google button gives the browser):
 *  - signed by Google (RS256, keys fetched + cached from Google's JWKS URL)
 *  - iss is Google, aud is OUR client ID (a token made for another app is refused), not expired
 *  - the email is verified by Google
 *
 * Deliberately NOT a JwtDecoder @Bean: the resource server must keep using our own access-token decoder.
 */
@Component
public class GoogleIdTokenVerifier {

    private static final String JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final String clientId;
    private volatile NimbusJwtDecoder decoder;     // created on first use (no network call at startup)

    public GoogleIdTokenVerifier(AuthProperties properties) {
        this.clientId = properties.googleClientId();
    }

    public boolean isEnabled() {
        return clientId != null && !clientId.isBlank();
    }

    public GoogleUser verify(String idToken) {
        Jwt jwt;
        try {
            jwt = decoder().decode(idToken);
        } catch (JwtException | IllegalArgumentException e) {
            throw new AuthenticationFailedException("Google sign-in failed. Please try again.");
        }
        if (!Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
            throw new AuthenticationFailedException("Your Google email address isn't verified");
        }
        return new GoogleUser(jwt.getSubject(), jwt.getClaimAsString("email"),
                jwt.getClaimAsString("name"), jwt.getClaimAsString("picture"));
    }

    private NimbusJwtDecoder decoder() {
        if (decoder == null) {
            synchronized (this) {
                if (decoder == null) {
                    NimbusJwtDecoder d = NimbusJwtDecoder.withJwkSetUri(JWKS_URL)
                            .jwsAlgorithm(SignatureAlgorithm.RS256).build();
                    d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                            new JwtTimestampValidator(), issuerValidator(), audienceValidator()));
                    decoder = d;
                }
            }
        }
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> issuerValidator() {
        return jwt -> ISSUERS.contains(jwt.getClaimAsString("iss"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Not issued by Google", null));
    }

    private OAuth2TokenValidator<Jwt> audienceValidator() {
        return jwt -> jwt.getAudience() != null && jwt.getAudience().contains(clientId)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token is for another app", null));
    }

    public record GoogleUser(String sub, String email, String name, String picture) {
    }
}
