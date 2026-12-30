package kz.foodcoop.catalogue.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Tag(name = "3. Catalogue")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class ProductController {
    private final CatalogueService service;
    private final ProductRepository products;

    record TierDto(@NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal fromQty,
                   @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal price) {}

    record ProductRequest(@NotBlank @Size(max = 200) String nameKk, @NotBlank @Size(max = 200) String nameRu,
                          @NotBlank @Size(max = 50) String category, @NotNull Product.Unit unit, boolean ssfp,
                          @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal wholesalePrice,
                          @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal minOrderQty,
                          @NotNull @PositiveOrZero @Digits(integer = 9, fraction = 3) BigDecimal availableQty,
                          @Positive @Digits(integer = 10, fraction = 2) BigDecimal retailReferencePrice,
                          @DecimalMin("0") @DecimalMax("50") @Digits(integer = 2, fraction = 2) BigDecimal socialDiscountPct,
                          @Size(max = 10) List<@Valid TierDto> tiers) {
        ProductRequest {
            tiers = tiers == null ? List.of() : tiers;
        }
    }

    record ProductDto(long id, long supplierId, String supplierName, String nameKk, String nameRu, String category,
                      Product.Unit unit, boolean ssfp, BigDecimal wholesalePrice, BigDecimal minOrderQty,
                      BigDecimal availableQty, BigDecimal retailReferencePrice, BigDecimal socialDiscountPct,
                      boolean active, List<TierDto> tiers) {
        static ProductDto of(Product p) {
            return new ProductDto(p.getId(), p.getSupplierId(), p.getSupplierName(), p.getNameKk(), p.getNameRu(), p.getCategory(),
                    p.getUnit(), p.isSsfp(), p.getWholesalePrice(), p.getMinOrderQty(), p.getAvailableQty(),
                    p.getRetailReferencePrice(), p.getSocialDiscountPct(), p.isActive(),
                    p.getTiers().stream().sorted(Comparator.comparing(Product.Tier::fromQty))
                            .map(t -> new TierDto(t.fromQty(), t.price())).toList());
        }
    }

    @GetMapping("/products")
    @Transactional(readOnly = true)
    public List<ProductDto> search(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) String category,
                                   @RequestParam(required = false) Long supplierId, @RequestParam(required = false) BigDecimal maxPrice,
                                   @RequestParam(defaultValue = "false") boolean ssfpOnly, @RequestParam(defaultValue = "0") int page) {
        String text = q.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String cat = category == null ? null : category.toUpperCase(Locale.ROOT);
        return products.search("%" + text + "%", cat, supplierId, maxPrice, ssfpOnly, PageRequest.of(Math.max(page, 0), 50))
                .map(ProductDto::of).toList();
    }

    @GetMapping("/products/{id}")
    @Transactional(readOnly = true)
    public ProductDto get(@PathVariable long id) {
        return products.findById(id).filter(Product::isActive).map(ProductDto::of).orElseThrow(ApiException::notFound);
    }

    @PreAuthorize("hasRole('SUPPLIER')")
    @GetMapping("/supplier/products")
    @Transactional(readOnly = true)
    public List<ProductDto> mine(@RequestParam(defaultValue = "0") int page) {
        return products.findBySupplierIdOrderByIdDesc(CurrentUser.get().id(), PageRequest.of(Math.max(page, 0), 50)).map(ProductDto::of).toList();
    }

    @PreAuthorize("hasRole('SUPPLIER')")
    @PostMapping("/supplier/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDto create(@Valid @RequestBody ProductRequest r) { return ProductDto.of(service.create(CurrentUser.get().id(), r)); }

    @PreAuthorize("hasRole('SUPPLIER')")
    @PutMapping("/supplier/products/{id}")
    @Transactional
    public ProductDto update(@PathVariable long id, @Valid @RequestBody ProductRequest r) {
        return ProductDto.of(service.update(CurrentUser.get().id(), id, r));
    }

    @PreAuthorize("hasRole('SUPPLIER')")
    @DeleteMapping("/supplier/products/{id}")
    public void archive(@PathVariable long id) { service.archive(CurrentUser.get().id(), id); }
}
