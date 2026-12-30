package kz.foodcoop.users.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.shared.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "1. Auth")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
class AuthController {
    private final AuthService auth;

    record PhoneRequest(@NotNull @Pattern(regexp = "\\+7\\d{10}") String phone) {}
    record CodeSent(String devCode) {}
    record VerifyRequest(@NotNull @Pattern(regexp = "\\+7\\d{10}") String phone, @NotNull @Pattern(regexp = "\\d{6}") String code) {}
    record FamilyRequest(@NotBlank String registrationToken, @NotBlank @Size(max = 100) String name, @NotNull Long districtId,
                         @NotBlank @Size(max = 200) String building, @NotNull @Min(1) @Max(30) Integer familySize) {}
    record BusinessRequest(@NotNull Role role, @NotBlank @Size(max = 200) String companyName, @NotBlank @Email String email,
                           @NotNull @Size(min = 8, max = 72) String password) {}
    record LoginRequest(@NotBlank String email, @NotBlank String password) {}
    record Token(String token) {}

    @PostMapping("/otp/request")
    CodeSent requestCode(@Valid @RequestBody PhoneRequest r) { return new CodeSent(auth.requestCode(r.phone())); }

    /** Returns an access token, or a registration token when the phone is new. */
    @PostMapping("/otp/verify")
    AuthService.Login verify(@Valid @RequestBody VerifyRequest r) { return auth.verifyCode(r.phone(), r.code()); }

    @PostMapping("/register/family")
    Token registerFamily(@Valid @RequestBody FamilyRequest r) {
        return new Token(auth.registerFamily(r.registrationToken(), r.name(), r.districtId(), r.building(), r.familySize()));
    }

    @PostMapping("/register/business")
    Token registerBusiness(@Valid @RequestBody BusinessRequest r) {
        return new Token(auth.registerBusiness(r.role(), r.companyName(), r.email(), r.password()));
    }

    @PostMapping("/login")
    Token login(@Valid @RequestBody LoginRequest r) { return new Token(auth.login(r.email(), r.password())); }
}
