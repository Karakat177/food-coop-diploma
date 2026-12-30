package kz.foodcoop.payments.internal;

import kz.foodcoop.shared.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/**
 * A local stand-in for Kaspi QR: no real money moves and the message format is our own, not the official Kaspi API.
 * With merchant access, write another PaymentProvider and adapt the webhook.
 */
@Slf4j
@Component
class KaspiSandbox implements PaymentProvider {
    private final byte[] secret;

    KaspiSandbox(AppProperties props) {
        String s = props.kaspi().webhookSecret();
        // a missing variable stays in the text as "${...}": anyone could then sign a fake payment
        if (s == null || s.length() < 16 || s.startsWith("${")) {
            throw new IllegalStateException("KASPI_WEBHOOK_SECRET must be set and have at least 16 characters");
        }
        secret = s.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Qr createQr(BigDecimal amount) {
        String ref = UUID.randomUUID().toString();
        return new Qr(ref, "foodcoop-sandbox://pay?ref=" + ref + "&amount=" + amount.toPlainString());
    }

    @Override
    public void refund(String providerRef, BigDecimal amount) { log.info("Sandbox refund {} KZT for {}", amount, providerRef); }

    String sign(String body) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean validSignature(String body, String signature) {
        return signature != null && MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }
}
