package kz.foodcoop.users.internal;

import kz.foodcoop.shared.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByPhone(String phone);
    Optional<AppUser> findByEmail(String email);
    boolean existsByRole(Role role);

    @Query("select u from AppUser u where (:role is null or u.role = :role) and (:status is null or u.status = :status) order by u.id desc")
    Page<AppUser> search(Role role, AppUser.Status status, Pageable page);
}

interface OtpCodeRepository extends JpaRepository<OtpCode, String> {}

interface SocialApplicationRepository extends JpaRepository<SocialApplication, Long> {
    Page<SocialApplication> findByStatusOrderById(SocialApplication.Status status, Pageable page);
    Optional<SocialApplication> findFirstByUserIdOrderByIdDesc(long userId);
}
