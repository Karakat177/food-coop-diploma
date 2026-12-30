package kz.foodcoop.pools.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.users.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** FR-33. */
@Tag(name = "9. Administration")
@RestController
@RequestMapping("/api/admin/pickup-points")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
class PickupPointAdminController {
    private final PickupPointRepository points;
    private final UserApi users;

    /** {@code responsibleUserId} hands over the goods of pools opened by suppliers. */
    record PointRequest(@NotBlank String name, @NotBlank String address, @NotBlank String openingHours, @NotNull Long districtId,
                        Long responsibleUserId, @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {}
    record Created(long id) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Created create(@Valid @RequestBody PointRequest r) { return new Created(save(new PickupPoint(), r)); }

    @PutMapping("/{id}")
    void update(@PathVariable long id, @Valid @RequestBody PointRequest r) { save(points.findById(id).orElseThrow(ApiException::notFound), r); }

    /** Open pools keep the point; new pools cannot choose it. */
    @DeleteMapping("/{id}")
    void deactivate(@PathVariable long id) {
        var p = points.findById(id).orElseThrow(ApiException::notFound);
        p.setActive(false);
        points.save(p);
    }

    private long save(PickupPoint p, PointRequest r) {
        users.requireDistrict(r.districtId());
        if (r.responsibleUserId() != null) users.get(r.responsibleUserId());
        p.setName(r.name());
        p.setAddress(r.address());
        p.setOpeningHours(r.openingHours());
        p.setDistrictId(r.districtId());
        p.setResponsibleUserId(r.responsibleUserId());
        p.setLat(r.lat());
        p.setLon(r.lon());
        return points.save(p).getId();
    }
}
