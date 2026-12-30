package kz.foodcoop.users.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.CurrentUser;
import kz.foodcoop.shared.FileStorage;
import kz.foodcoop.shared.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@Tag(name = "9. Administration")
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
class AdminUserController {
    private final UserService service;
    private final AppUserRepository users;
    private final SocialApplicationRepository applications;

    record UserRow(long id, Role role, AppUser.Status status, String name, String phone, String email) {}
    record ApplicationRow(long id, long userId, SocialApplication.Category category, SocialApplication.Status status, Instant createdAt) {}
    record Rejection(@NotBlank String reason) {}

    @GetMapping("/users")
    List<UserRow> list(@RequestParam(required = false) Role role, @RequestParam(required = false) AppUser.Status status,
                       @RequestParam(defaultValue = "0") int page) {
        return users.search(role, status, PageRequest.of(Math.max(page, 0), 50))
                .map(u -> new UserRow(u.getId(), u.getRole(), u.getStatus(), u.getDisplayName(), u.getPhone(), u.getEmail())).toList();
    }

    @PostMapping("/users/{id}/approve")
    void approve(@PathVariable long id) { service.setStatus(id, CurrentUser.get().id(), AppUser.Status.ACTIVE); }

    @PostMapping("/users/{id}/block")
    void block(@PathVariable long id) { service.setStatus(id, CurrentUser.get().id(), AppUser.Status.BLOCKED); }

    @GetMapping("/social-applications")
    List<ApplicationRow> applications(@RequestParam(defaultValue = "PENDING") SocialApplication.Status status,
                                      @RequestParam(defaultValue = "0") int page) {
        return applications.findByStatusOrderById(status, PageRequest.of(Math.max(page, 0), 50))
                .map(a -> new ApplicationRow(a.getId(), a.getUserId(), a.getCategory(), a.getStatus(), a.getCreatedAt())).toList();
    }

    /** NFR-05: the only way to read a document, for administrators only. */
    @GetMapping("/social-applications/{id}/document")
    ResponseEntity<byte[]> document(@PathVariable long id) {
        var a = applications.findById(id).orElseThrow(ApiException::notFound);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(FileStorage.contentType(a.getDocumentKey())))
                .cacheControl(CacheControl.noStore()).body(service.document(a));
    }

    @PostMapping("/social-applications/{id}/approve")
    void approveApplication(@PathVariable long id) { service.decide(id, CurrentUser.get().id(), true, null); }

    @PostMapping("/social-applications/{id}/reject")
    void rejectApplication(@PathVariable long id, @Valid @RequestBody Rejection r) {
        service.decide(id, CurrentUser.get().id(), false, r.reason());
    }
}
