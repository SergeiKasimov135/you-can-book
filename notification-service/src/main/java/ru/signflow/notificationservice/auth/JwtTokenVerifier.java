package ru.signflow.notificationservice.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

@Component
public class JwtTokenVerifier {
    private final NimbusJwtDecoder decoder;

    public JwtTokenVerifier(@Value("${app.jwt.secret}") String secret) {
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must be at least 32 bytes for HS256");
        }
        this.decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        this.decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
    }

    public AuthenticatedUser verify(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("JWT is required");
        }
        Jwt jwt = decoder.decode(token);
        try {
            long userId = Long.parseLong(jwt.getSubject());
            if (userId <= 0 || jwt.getExpiresAt() == null) {
                throw new IllegalArgumentException("JWT is missing a valid subject or expiration");
            }
            return new AuthenticatedUser(userId, jwt.getExpiresAt());
        } catch (NumberFormatException | NullPointerException ex) {
            throw new JwtException("JWT subject must be a positive user ID", ex);
        }
    }
}
