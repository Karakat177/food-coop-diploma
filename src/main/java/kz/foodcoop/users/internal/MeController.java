package kz.foodcoop.users.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import kz.foodcoop.shared.CurrentUser;
import kz.foodcoop.shared.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Tag(name = "2. Profile")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class MeController {
    private final UserService users;

    record Profile(long id, Role role, AppUser.Status status, String name, String phone, String email, Long districtId,
                   String building, Integer familySize, AppUser.SocialStatus socialStatus, String socialRejectReason) {}

    @GetMapping("/districts")
    List<UserService.District> districts() { return users.districts(); }

    @GetMapping("/me")
    Profile me() {
        AppUser u = users.find(CurrentUser.get().id());
        var last = users.lastApplication(u.getId());
        String reason = last != null && last.getStatus() == SocialApplication.Status.REJECTED ? last.getReason() : null;
        return new Profile(u.getId(), u.getRole(), u.getStatus(), u.getDisplayName(), u.getPhone(), u.getEmail(),
                u.getDistrictId(), u.getBuilding(), u.getFamilySize(), u.getSocialStatus(), reason);
    }

    @PreAuthorize("hasRole('FAMILY')")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping(path = "/me/social-application", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    void apply(@RequestParam SocialApplication.Category category, @RequestPart MultipartFile document) {
        users.applyForSocialStatus(CurrentUser.get().id(), category, document);
    }
}
