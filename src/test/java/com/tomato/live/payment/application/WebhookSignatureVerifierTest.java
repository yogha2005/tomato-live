package com.tomato.live.payment.application;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "whsec_aiopen_r2_test";
    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(
            SECRET, Duration.ofMinutes(5), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void verifiesHmacAgainstExactRawBody() throws Exception {
        byte[] body = "{\"id\":\"evt-1\",\"type\":\"payment.succeeded\"}".getBytes(StandardCharsets.UTF_8);
        String signature = signature(NOW.getEpochSecond(), body);

        assertDoesNotThrow(() -> verifier.verify("t=" + NOW.getEpochSecond() + ",v1=" + signature, body));
    }

    @Test
    void rejectsChangedBody() throws Exception {
        long timestamp = NOW.getEpochSecond();
        byte[] signedBody = "{\"amount\":500}".getBytes(StandardCharsets.UTF_8);
        byte[] changedBody = "{\"amount\":501}".getBytes(StandardCharsets.UTF_8);

        assertThrows(InvalidWebhookSignatureException.class,
                () -> verifier.verify("t=" + timestamp + ",v1=" + signature(timestamp, signedBody), changedBody));
    }

    @Test
    void rejectsExpiredSignature() throws Exception {
        long timestamp = NOW.minus(Duration.ofMinutes(6)).getEpochSecond();
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);

        assertThrows(InvalidWebhookSignatureException.class,
                () -> verifier.verify("t=" + timestamp + ",v1=" + signature(timestamp, body), body));
    }

    @Test
    void rejectsMalformedHeader() {
        assertThrows(InvalidWebhookSignatureException.class,
                () -> verifier.verify("v1=not-a-signature", "{}".getBytes(StandardCharsets.UTF_8)));
    }

    private String signature(long timestamp, byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }
}