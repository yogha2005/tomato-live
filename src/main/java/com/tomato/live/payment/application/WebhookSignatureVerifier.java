package com.tomato.live.payment.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class WebhookSignatureVerifier {

    private static final Pattern SIGNATURE_PATTERN = Pattern.compile("t=([0-9]+),v1=([0-9a-fA-F]{64})");
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final Duration tolerance;
    private final Clock clock;

    @Autowired
    public WebhookSignatureVerifier(
            @Value("${app.payment.webhook.secret}") String secret,
            @Value("${app.payment.webhook.tolerance:PT5M}") Duration tolerance) {
        this(secret, tolerance, Clock.systemUTC());
    }

    WebhookSignatureVerifier(String secret, Duration tolerance, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Payment webhook secret must not be blank");
        }
        if (tolerance == null || tolerance.isNegative() || tolerance.isZero()) {
            throw new IllegalArgumentException("Webhook timestamp tolerance must be positive");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.tolerance = tolerance;
        this.clock = clock;
    }

    public void verify(String signatureHeader, byte[] rawBody) {
        if (signatureHeader == null || rawBody == null) {
            throw new InvalidWebhookSignatureException();
        }
        Matcher matcher = SIGNATURE_PATTERN.matcher(signatureHeader);
        if (!matcher.matches()) {
            throw new InvalidWebhookSignatureException();
        }

        long timestamp;
        try {
            timestamp = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw new InvalidWebhookSignatureException();
        }
        Instant signedAt;
        try {
            signedAt = Instant.ofEpochSecond(timestamp);
        } catch (RuntimeException exception) {
            throw new InvalidWebhookSignatureException();
        }
        if (Duration.between(signedAt, clock.instant()).abs().compareTo(tolerance) > 0) {
            throw new InvalidWebhookSignatureException();
        }

        byte[] expected = calculateSignature(timestamp, rawBody);
        byte[] provided = HexFormat.of().parseHex(matcher.group(2));
        if (!MessageDigest.isEqual(expected, provided)) {
            throw new InvalidWebhookSignatureException();
        }
    }

    private byte[] calculateSignature(long timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(rawBody);
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }
}