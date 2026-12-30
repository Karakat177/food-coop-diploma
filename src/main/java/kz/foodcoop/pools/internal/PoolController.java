package kz.foodcoop.pools.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.payments.PaymentApi;
import kz.foodcoop.payments.PaymentView;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.CurrentUser;
import kz.foodcoop.shared.Role;
import kz.foodcoop.users.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "4. Pools")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class PoolController {
    private final PoolService service;
    private final PoolQueries queries;
    private final PoolRepository pools;
    private final ParticipationRepository participations;
    private final PaymentApi payments;
    private final UserApi users;

    record LineRequest(@NotNull Long productId, @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal qty) {}
    record CreateRequest(@NotEmpty @Size(max = 20) List<@Valid LineRequest> items, @NotNull Long pickupPointId,
                         @NotNull Instant deadline, @NotNull LocalDate expectedDeliveryDate) {}
    record JoinRequest(@NotEmpty @Size(max = 20) List<@Valid LineRequest> items) {}
    record HandoverRequest(@NotBlank String pickupToken) {}

    record MyItem(long productId, String nameKk, String nameRu, String unit, BigDecimal qty, BigDecimal grossAmount, BigDecimal discountAmount) {}
    /** {@code pickupToken} is shown as a QR code at the pick-up point; it appears after payment. */
    record MyParticipation(long id, Participation.Status status, BigDecimal shareAmount, Instant payUntil, String pickupToken,
                           List<MyItem> items, PaymentView payment, PoolQueries.PoolCard pool) {}
    record ParticipantRow(long participationId, String name, Participation.Status status, BigDecimal shareAmount, List<MyItem> items) {}

    private static List<PoolService.Line> lines(List<LineRequest> items) {
        return items.stream().map(i -> new PoolService.Line(i.productId(), i.qty())).toList();
    }

    private static List<MyItem> items(Participation p) {
        return p.getItems().stream().map(i -> new MyItem(i.getPoolItem().getProductId(), i.getPoolItem().getNameKk(), i.getPoolItem().getNameRu(),
                i.getPoolItem().getUnit(), i.getQty(), i.getGrossAmount(), i.getDiscountAmount())).toList();
    }

    private MyParticipation mine(Participation p, Map<Long, PaymentView> pay, Map<Long, PoolQueries.PoolCard> cards) {
        boolean paid = p.getStatus() == Participation.Status.PAID;
        return new MyParticipation(p.getId(), p.getStatus(), p.getShareAmount(), p.getPayUntil(), paid ? p.getPickupToken() : null,
                items(p), pay.get(p.getId()), cards.get(p.getPoolId()));
    }

    static void requirePosition(Double lat, Double lon, Integer radiusM) {
        if ((lat == null) != (lon == null) || (lat != null && (Math.abs(lat) > 90 || Math.abs(lon) > 180))
                || (radiusM != null && (radiusM < 1 || radiusM > 50_000))) throw ApiException.badRequest("VALIDATION");
    }

    @GetMapping("/pools")
    List<PoolQueries.PoolCard> open(@RequestParam(required = false) Double lat, @RequestParam(required = false) Double lon,
                                    @RequestParam(required = false) Integer radiusM, @RequestParam(required = false) Long districtId,
                                    @RequestParam(required = false) Long productId, @RequestParam(defaultValue = "0") int page) {
        requirePosition(lat, lon, radiusM);
        return queries.open(lat, lon, radiusM, districtId, productId, page);
    }

    @GetMapping("/pools/{id}")
    PoolQueries.PoolCard get(@PathVariable long id) { return queries.one(id); }

    @GetMapping("/pickup-points")
    List<PoolQueries.PointDto> points(@RequestParam(required = false) Double lat, @RequestParam(required = false) Double lon,
                                      @RequestParam(required = false) Integer radiusM, @RequestParam(required = false) Long districtId) {
        requirePosition(lat, lon, radiusM);
        return queries.points(lat, lon, radiusM, districtId);
    }

    /** A family opens a pool as an organiser; a supplier opens a pool for its own products. */
    @PreAuthorize("hasAnyRole('FAMILY','SUPPLIER')")
    @PostMapping("/pools")
    @ResponseStatus(HttpStatus.CREATED)
    PoolQueries.PoolCard create(@Valid @RequestBody CreateRequest r) {
        return queries.one(service.create(CurrentUser.get(), lines(r.items()), r.pickupPointId(), r.deadline(), r.expectedDeliveryDate()));
    }

    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/pools/{id}/join")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public MyParticipation join(@PathVariable long id, @Valid @RequestBody JoinRequest r) {
        Participation p = participations.findById(service.join(id, CurrentUser.get().id(), lines(r.items()))).orElseThrow();
        return mine(p, payments.byParticipations(List.of(p.getId())), queries.byIds(List.of(id)));
    }

    @PreAuthorize("hasAnyRole('FAMILY','SUPPLIER','ADMIN')")
    @PostMapping("/pools/{id}/cancel")
    void cancel(@PathVariable long id) { service.cancel(id, CurrentUser.get()); }

    @PreAuthorize("hasAnyRole('FAMILY','SUPPLIER','RETAILER')")
    @GetMapping("/me/managed-pools")
    List<PoolQueries.PoolCard> managed() { return queries.managedBy(CurrentUser.get().id()); }

    /** For the people who run the pool: who takes part and who has already collected. */
    @PreAuthorize("hasAnyRole('FAMILY','SUPPLIER','RETAILER','ADMIN')")
    @GetMapping("/pools/{id}/participants")
    @Transactional(readOnly = true)
    public List<ParticipantRow> participants(@PathVariable long id) {
        requireManager(id);
        var list = participations.findByPoolIdOrderById(id);
        var names = users.names(list.stream().map(Participation::getFamilyId).toList());
        return list.stream().map(p -> new ParticipantRow(p.getId(), names.get(p.getFamilyId()), p.getStatus(), p.getShareAmount(), items(p))).toList();
    }

    @GetMapping("/pools/{id}/merge-suggestions")
    List<PoolQueries.MergeCandidate> mergeSuggestions(@PathVariable long id) {
        requireManager(id);
        return queries.mergeCandidates(id);
    }

    private void requireManager(long poolId) {
        var me = CurrentUser.get();
        Pool pool = pools.findById(poolId).orElseThrow(ApiException::notFound);
        if (!me.is(Role.ADMIN) && me.id() != pool.getCreatedBy() && me.id() != pool.getHandoverUserId() && me.id() != pool.getSupplierId()) {
            throw ApiException.forbidden("ACCESS_DENIED");
        }
    }

    @PreAuthorize("hasRole('FAMILY')")
    @GetMapping("/me/participations")
    @Transactional(readOnly = true)
    public List<MyParticipation> mine() {
        var list = participations.findByFamilyIdOrderByIdDesc(CurrentUser.get().id());
        var pay = payments.byParticipations(list.stream().map(Participation::getId).toList());
        var cards = queries.byIds(list.stream().map(Participation::getPoolId).distinct().toList());
        return list.stream().map(p -> mine(p, pay, cards)).toList();
    }

    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/me/participations/{id}/leave")
    void leave(@PathVariable long id) { service.leave(id, CurrentUser.get().id()); }

    @PreAuthorize("hasAnyRole('FAMILY','SUPPLIER','RETAILER')")
    @PostMapping("/pools/handover")
    @Transactional
    public ParticipantRow handover(@Valid @RequestBody HandoverRequest r) {
        Participation p = service.handOver(r.pickupToken(), CurrentUser.get().id());
        return new ParticipantRow(p.getId(), users.get(p.getFamilyId()).displayName(), p.getStatus(), p.getShareAmount(), items(p));
    }
}
