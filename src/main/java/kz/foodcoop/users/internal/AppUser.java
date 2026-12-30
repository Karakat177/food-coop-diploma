package kz.foodcoop.users.internal;

import jakarta.persistence.*;
import kz.foodcoop.shared.Role;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "app_user", schema = "users")
@Getter
@Setter
class AppUser {
    enum Status { PENDING, ACTIVE, BLOCKED }
    enum SocialStatus { NONE, PENDING, VERIFIED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private Role role;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String displayName;
    private String phone;
    private String email;
    private String passwordHash;
    private Long districtId;
    private String building;
    private Integer familySize;
    @Enumerated(EnumType.STRING)
    private SocialStatus socialStatus = SocialStatus.NONE;
    private Instant createdAt;
}
