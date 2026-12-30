package kz.foodcoop.users.internal;

import kz.foodcoop.shared.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Locale;

@Service
@RequiredArgsConstructor
class AuthService implements ApplicationRunner {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final AppUserRepository users;
    private final OtpCodeRepository codes;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final SmsSender sms;
    private final Locks locks;
    private final AppProperties props;
    private final Clock clock;
    private final kz.foodcoop.users.UserApi districts;

    /** @return the code when app.otp.expose-code is on (demo), otherwise null */
    @Transactional
    public String requestCode(String phone) {
        locks.lock("otp", phone.hashCode());
        var now = clock.instant();
        OtpCode otp = codes.findById(phone).orElseGet(OtpCode::new);
        requireNotBlocked(otp);
        if (otp.getSentAt() != null && now.isBefore(otp.getSentAt().plus(props.otp().resendAfter()))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_OFTEN");
        }
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        otp.setPhone(phone);
        otp.setCodeHash(passwords.encode(code));
        otp.setSentAt(now);
        otp.setExpiresAt(now.plus(props.otp().ttl()));
        // attempts are not reset here: asking for a new code must not give extra guesses
        codes.save(otp);
        sms.send(phone, "FoodCoop: " + code);
        return props.otp().exposeCode() ? code : null;
    }

    record Login(String token, String registrationToken) {}

    /** FR-01. Failed attempts must be saved although the method throws, hence noRollbackFor. */
    @Transactional(noRollbackFor = ApiException.class)
    public Login verifyCode(String phone, String code) {
        locks.lock("otp", phone.hashCode());
        OtpCode otp = codes.findById(phone).orElseThrow(() -> ApiException.badRequest("OTP_WRONG"));
        requireNotBlocked(otp);
        var now = clock.instant();
        if (otp.getCodeHash() == null || now.isAfter(otp.getExpiresAt())) throw ApiException.badRequest("OTP_EXPIRED");
        if (!passwords.matches(code, otp.getCodeHash())) {
            otp.setAttempts(otp.getAttempts() + 1);
            if (otp.getAttempts() >= props.otp().maxAttempts()) {
                otp.setBlockedUntil(now.plus(props.otp().block()));
                otp.setAttempts(0);
                otp.setCodeHash(null);
            }
            throw ApiException.badRequest("OTP_WRONG");
        }
        codes.delete(otp); // a code works once
        return users.findByPhone(phone)
                .map(u -> new Login(accessFor(u), null))
                .orElseGet(() -> new Login(null, tokens.registration(phone)));
    }

    private void requireNotBlocked(OtpCode otp) {
        if (otp.getBlockedUntil() != null && clock.instant().isBefore(otp.getBlockedUntil())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_BLOCKED");
        }
    }

    private String accessFor(AppUser user) {
        if (user.getStatus() == AppUser.Status.BLOCKED) throw ApiException.forbidden("ACCOUNT_BLOCKED");
        return tokens.access(user.getId());
    }

    @Transactional
    public String registerFamily(String registrationToken, String name, long districtId, String building, int familySize) {
        String phone = tokens.phoneFrom(registrationToken);
        if (users.findByPhone(phone).isPresent()) throw ApiException.conflict("ALREADY_REGISTERED");
        districts.requireDistrict(districtId);
        var user = newUser(Role.FAMILY, AppUser.Status.ACTIVE, name);
        user.setPhone(phone);
        user.setDistrictId(districtId);
        user.setBuilding(building);
        user.setFamilySize(familySize);
        return tokens.access(users.save(user).getId());
    }

    @Transactional
    public String registerBusiness(Role role, String name, String email, String password) {
        if (role != Role.SUPPLIER && role != Role.RETAILER) throw ApiException.badRequest("VALIDATION");
        String mail = email.toLowerCase(Locale.ROOT);
        if (users.findByEmail(mail).isPresent()) throw ApiException.conflict("ALREADY_REGISTERED");
        var user = newUser(role, AppUser.Status.PENDING, name);
        user.setEmail(mail);
        user.setPasswordHash(passwords.encode(password));
        return tokens.access(users.save(user).getId());
    }

    @Transactional(readOnly = true)
    public String login(String email, String password) {
        return users.findByEmail(email.toLowerCase(Locale.ROOT))
                .filter(u -> passwords.matches(password, u.getPasswordHash()))
                .map(this::accessFor)
                .orElseThrow(() -> ApiException.unauthorized("BAD_CREDENTIALS"));
    }

    private AppUser newUser(Role role, AppUser.Status status, String name) {
        var user = new AppUser();
        user.setRole(role);
        user.setStatus(status);
        user.setDisplayName(name);
        user.setCreatedAt(clock.instant());
        return user;
    }

    /** Creates the first administrator from ADMIN_EMAIL and ADMIN_PASSWORD. */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var admin = props.admin();
        if (admin.email() == null || admin.email().isBlank() || users.existsByRole(Role.ADMIN)) return;
        if (admin.password() == null || admin.password().length() < 10) {
            throw new IllegalStateException("ADMIN_PASSWORD must have at least 10 characters");
        }
        var user = newUser(Role.ADMIN, AppUser.Status.ACTIVE, "Administrator");
        user.setEmail(admin.email().toLowerCase(Locale.ROOT));
        user.setPasswordHash(passwords.encode(admin.password()));
        users.save(user);
    }
}
