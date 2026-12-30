package kz.foodcoop.payments.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment", schema = "payments")
@Getter
@Setter
class Payment {
    enum Status { PENDING, PAID, CANCELLED, REFUNDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long participationId;
    private long poolId;
    private long payerId;
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String providerRef;
    private String qrPayload;
    private Instant createdAt;
    private Instant paidAt;
    private Instant refundedAt;
}
