package kz.foodcoop.payments.internal;

import java.math.BigDecimal;

/** Port for a payment system (AD-4). Kaspi today, Halyk or another provider later. */
interface PaymentProvider {
    record Qr(String providerRef, String payload) {}

    Qr createQr(BigDecimal amount);

    void refund(String providerRef, BigDecimal amount);
}
