package kz.foodcoop.users.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "otp_code", schema = "users")
@Getter
@Setter
class OtpCode {
    @Id
    private String phone;
    private String codeHash;
    private Instant sentAt;
    private Instant expiresAt;
    private int attempts;
    private Instant blockedUntil;
}
