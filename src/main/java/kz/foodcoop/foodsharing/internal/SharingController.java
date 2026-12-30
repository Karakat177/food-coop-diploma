package kz.foodcoop.foodsharing.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.foodsharing.internal.SharingService.ListingDto;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.CurrentUser;
import kz.foodcoop.shared.FileStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Tag(name = "7. Food sharing")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class SharingController {
    private final SharingService service;
    private final ListingRepository listings;
    private final ReservationRepository reservations;
    private final FileStorage files;

    /** Photo, expiry date and storage conditions are mandatory (interviews R1–R3). */
    record ListingRequest(@NotBlank @Size(max = 200) String name, @NotBlank String photoKey, @NotBlank @Size(max = 500) String storageConditions,
                          @NotNull @Min(1) @Max(10000) Integer qty, @NotNull @Positive @Digits(integer = 5, fraction = 3) BigDecimal itemWeightKg,
                          @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal originalPrice,
                          @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal price, @NotNull Instant expiresAt,
                          @NotNull Instant pickupFrom, @NotNull Instant pickupTo, @NotBlank @Size(max = 300) String address,
                          @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat, @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {}
    record ReserveRequest(@NotNull @Min(1) Integer qty) {}
    record CollectRequest(@NotBlank String pickupCode) {}
    record PhotoKey(String photoKey) {}
    record ReservationDto(long id, Reservation.Status status, int qty, String pickupCode, BigDecimal toPay, BigDecimal saved,
                          Instant expiresAt, ListingDto listing) {
        static ReservationDto of(Reservation r) {
            var l = r.getListing();
            var qty = BigDecimal.valueOf(r.getQty());
            return new ReservationDto(r.getId(), r.getStatus(), r.getQty(), r.getPickupCode(), l.getPrice().multiply(qty),
                    l.getOriginalPrice().subtract(l.getPrice()).multiply(qty), r.getExpiresAt(), SharingService.dto(l));
        }
    }

    @PreAuthorize("hasRole('RETAILER')")
    @PostMapping(path = "/retailer/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    PhotoKey upload(@RequestPart MultipartFile photo) { return new PhotoKey(files.save("photos", photo, false)); }

    /** Photos are public. Only this folder is served, so documents cannot be read here. */
    @GetMapping("/files/photos/{file}")
    ResponseEntity<byte[]> photo(@PathVariable String file) {
        if (!file.matches("[0-9a-f-]{36}\\.(jpg|png)")) throw ApiException.notFound();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(FileStorage.contentType(file))).body(files.get("photos/" + file));
    }

    @PreAuthorize("hasRole('RETAILER')")
    @PostMapping("/retailer/listings")
    @ResponseStatus(HttpStatus.CREATED)
    ListingDto publish(@Valid @RequestBody ListingRequest r) { return SharingService.dto(service.publish(CurrentUser.get().id(), r)); }

    @PreAuthorize("hasRole('RETAILER')")
    @GetMapping("/retailer/listings")
    List<ListingDto> mine() { return listings.findTop100ByRetailerIdOrderByIdDesc(CurrentUser.get().id()).stream().map(SharingService::dto).toList(); }

    @PreAuthorize("hasRole('RETAILER')")
    @PostMapping("/retailer/listings/{id}/close")
    void close(@PathVariable long id) { service.close(id, CurrentUser.get().id()); }

    @PreAuthorize("hasRole('RETAILER')")
    @PostMapping("/retailer/reservations/collect")
    ReservationDto collect(@Valid @RequestBody CollectRequest r) {
        return ReservationDto.of(service.collect(r.pickupCode().strip().toUpperCase(Locale.ROOT), CurrentUser.get().id()));
    }

    @GetMapping("/listings")
    List<ListingDto> near(@RequestParam(required = false) Double lat, @RequestParam(required = false) Double lon,
                          @RequestParam(defaultValue = "5000") @Min(1) @Max(50000) int radiusM, @RequestParam(defaultValue = "0") int page) {
        if ((lat == null) != (lon == null) || (lat != null && (Math.abs(lat) > 90 || Math.abs(lon) > 180))) throw ApiException.badRequest("VALIDATION");
        return service.near(lat, lon, radiusM, page);
    }

    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/listings/{id}/reserve")
    @ResponseStatus(HttpStatus.CREATED)
    ReservationDto reserve(@PathVariable long id, @Valid @RequestBody ReserveRequest r) {
        return ReservationDto.of(service.reserve(id, CurrentUser.get().id(), r.qty()));
    }

    @PreAuthorize("hasRole('FAMILY')")
    @GetMapping("/me/reservations")
    @Transactional(readOnly = true)
    public List<ReservationDto> myReservations() { return reservations.ofFamily(CurrentUser.get().id()).stream().map(ReservationDto::of).toList(); }

    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/me/reservations/{id}/cancel")
    void cancel(@PathVariable long id) { service.cancel(id, CurrentUser.get().id()); }
}
