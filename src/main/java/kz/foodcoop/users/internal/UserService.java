package kz.foodcoop.users.internal;

import kz.foodcoop.shared.*;
import kz.foodcoop.users.SocialStatusDecided;
import kz.foodcoop.users.UserApi;
import kz.foodcoop.users.UserView;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
class UserService implements UserApi {
    private final AppUserRepository users;
    private final SocialApplicationRepository applications;
    private final FileStorage files;
    private final Locks locks;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    record District(long id, String nameKk, String nameRu) {}

    @Transactional(readOnly = true)
    public List<District> districts() {
        return jdbc.sql("SELECT id, name_kk, name_ru FROM users.district ORDER BY id").query(District.class).list();
    }

    @Override
    @Transactional(readOnly = true)
    public UserView get(long userId) {
        AppUser u = find(userId);
        return new UserView(u.getId(), u.getRole(), u.getDisplayName(), u.getDistrictId(),
                u.getStatus() == AppUser.Status.ACTIVE, u.getSocialStatus() == AppUser.SocialStatus.VERIFIED);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, String> names(Collection<Long> ids) {
        return users.findAllById(ids).stream().collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName));
    }

    @Override
    @Transactional(readOnly = true)
    public void requireDistrict(long districtId) {
        if (districts().stream().noneMatch(d -> d.id() == districtId)) throw ApiException.badRequest("DISTRICT_UNKNOWN");
    }

    AppUser find(long id) { return users.findById(id).orElseThrow(ApiException::notFound); }

    SocialApplication lastApplication(long userId) { return applications.findFirstByUserIdOrderByIdDesc(userId).orElse(null); }

    /** FR-04: a family sends a document; an administrator decides. */
    public void applyForSocialStatus(long userId, SocialApplication.Category category, MultipartFile document) {
        locks.lock("user", userId);
        AppUser user = find(userId);
        if (user.getSocialStatus() != AppUser.SocialStatus.NONE) throw ApiException.conflict("SOCIAL_ALREADY");
        var a = new SocialApplication();
        a.setUserId(userId);
        a.setCategory(category);
        a.setDocumentKey(files.save("social-documents", document, true));
        a.setStatus(SocialApplication.Status.PENDING);
        a.setCreatedAt(clock.instant());
        applications.save(a);
        user.setSocialStatus(AppUser.SocialStatus.PENDING);
    }

    public void decide(long applicationId, long adminId, boolean approve, String reason) {
        long userId = applications.findById(applicationId).orElseThrow(ApiException::notFound).getUserId();
        locks.lock("user", userId);
        // guards against two administrators deciding at once
        int changed = jdbc.sql("""
                        UPDATE users.social_status_application SET status = :status, reason = :reason, reviewed_by = :admin, reviewed_at = now()
                        WHERE id = :id AND status = 'PENDING'""")
                .param("status", approve ? "APPROVED" : "REJECTED").param("reason", reason)
                .param("admin", adminId).param("id", applicationId).update();
        if (changed == 0) throw ApiException.conflict("ALREADY_DECIDED");
        find(userId).setSocialStatus(approve ? AppUser.SocialStatus.VERIFIED : AppUser.SocialStatus.NONE);
        events.publishEvent(new SocialStatusDecided(userId, approve, reason));
    }

    byte[] document(SocialApplication a) { return files.get(a.getDocumentKey()); }

    /** FR-02, FR-32: approve, block or unblock an account. */
    public void setStatus(long userId, long adminId, AppUser.Status status) {
        if (userId == adminId) throw ApiException.badRequest("OWN_ACCOUNT");
        find(userId).setStatus(status);
    }
}
