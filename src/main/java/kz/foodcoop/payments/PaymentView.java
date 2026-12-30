package kz.foodcoop.payments;

import java.math.BigDecimal;

/** {@code providerRef} identifies the QR code, {@code qrPayload} is the text encoded in it. */
public record PaymentView(long id, BigDecimal amount, String status, String providerRef, String qrPayload) {}
