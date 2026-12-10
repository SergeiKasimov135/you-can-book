package ru.signflow.notificationservice.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtTokenVerifierTest {
    private static final String SECRET = "dev-secret-change-me-at-least-32-bytes-long";

    @Test
    void acceptsPythonCompatibleHs256Token() throws Exception {
        long expiry = Instant.now().plusSeconds(120).getEpochSecond();
        String token = sign("{\"sub\":\"42\",\"exp\":" + expiry + "}", SECRET);

        assertEquals(42L, new JwtTokenVerifier(SECRET).verify(token).userId());
    }

    @Test
    void rejectsExpiredAndWronglySignedTokens() throws Exception {
        long expiry = Instant.now().minusSeconds(120).getEpochSecond();
        String expired = sign("{\"sub\":\"42\",\"exp\":" + expiry + "}", SECRET);
        String wrongKey = sign("{\"sub\":\"42\",\"exp\":4102444800}",
                "another-dev-secret-at-least-32-bytes-long");
        JwtTokenVerifier verifier = new JwtTokenVerifier(SECRET);

        assertThrows(JwtException.class, () -> verifier.verify(expired));
        assertThrows(JwtException.class, () -> verifier.verify(wrongKey));
    }

    private static String sign(String payload, String secret) throws Exception {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}"
                .getBytes(StandardCharsets.UTF_8));
        String body = encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + body;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return signingInput + "." + encoder.encodeToString(
                mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
    }
}
