package com.kavindu.stagepass.auth.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Access tokens: HS256 JWTs made and checked with Spring Security's own JWT support.
 * We issue AND verify them ourselves (one service), so a shared HMAC key is enough;
 * with several services you would switch to RS256 and publish the public key (JWKS).
 *
 * Reads the secret with @Value (not AuthProperties) so @WebMvcTest slices that import
 * SecurityConfig + JwtConfig don't need configuration-properties scanning.
 */
@Configuration(proxyBeanMethods = false)
public class JwtConfig {

    public static final String ISSUER = "stagepass";
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;

    public JwtConfig(@Value("${app.auth.jwt-secret:}") String secret) {
        byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("app.auth.jwt-secret (JWT_SECRET) must be at least " + MIN_SECRET_BYTES
                    + " characters. Generate one with: openssl rand -base64 48");
        }
        this.key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));   // exp/nbf + iss must be ours
        return decoder;
    }
}
