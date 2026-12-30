package kz.foodcoop.users.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "social_status_application", schema = "users")
@Getter
@Setter
class SocialApplication {
    enum Category { TSA_RECIPIENT, LARGE_FAMILY }
    enum Status { PENDING, APPROVED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    @Enumerated(EnumType.STRING)
    private Category category;
    private String documentKey;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String reason;
    private Long reviewedBy;
    private Instant createdAt;
    private Instant reviewedAt;
}
