package kz.foodcoop.catalogue.internal;

import kz.foodcoop.catalogue.CatalogueApi;
import kz.foodcoop.catalogue.ProductView;
import kz.foodcoop.catalogue.internal.ProductController.ProductRequest;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.users.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashSet;

@Service
@RequiredArgsConstructor
@Transactional
class CatalogueService implements CatalogueApi {
    private final ProductRepository products;
    private final UserApi users;
    private final Clock clock;

    /** FR-06. */
    public Product create(long supplierId, ProductRequest r) {
        var p = new Product();
        p.setSupplierId(supplierId);
        p.setSupplierName(users.get(supplierId).displayName());
        p.setCreatedAt(clock.instant());
        apply(p, r);
        return products.save(p);
    }

    /** Open pools keep the price they were created with. */
    public Product update(long supplierId, long id, ProductRequest r) {
        Product p = own(supplierId, id);
        apply(p, r);
        return p;
    }

    public void archive(long supplierId, long id) { own(supplierId, id).setActive(false); }

    private Product own(long supplierId, long id) {
        return products.findById(id).filter(p -> p.getSupplierId() == supplierId).orElseThrow(ApiException::notFound);
    }

    private static void apply(Product p, ProductRequest r) {
        var tiers = new HashSet<Product.Tier>();
        var thresholds = new HashSet<BigDecimal>();
        BigDecimal previous = r.wholesalePrice();
        for (var t : r.tiers().stream().sorted((a, b) -> a.fromQty().compareTo(b.fromQty())).toList()) {
            if (!thresholds.add(t.fromQty().stripTrailingZeros()) || t.price().compareTo(previous) >= 0) {
                throw ApiException.badRequest("TIERS_ORDER");
            }
            previous = t.price();
            tiers.add(new Product.Tier(t.fromQty(), t.price()));
        }
        p.setNameKk(r.nameKk().strip());
        p.setNameRu(r.nameRu().strip());
        p.setCategory(r.category().strip().toUpperCase(java.util.Locale.ROOT));
        p.setUnit(r.unit());
        p.setSsfp(r.ssfp());
        p.setWholesalePrice(r.wholesalePrice());
        p.setMinOrderQty(r.minOrderQty());
        p.setAvailableQty(r.availableQty());
        p.setRetailReferencePrice(r.retailReferencePrice());
        p.setSocialDiscountPct(r.socialDiscountPct() == null ? BigDecimal.ZERO : r.socialDiscountPct());
        p.getTiers().clear();
        p.getTiers().addAll(tiers);
    }

    private Product active(long id) {
        return products.findById(id).filter(Product::isActive).orElseThrow(ApiException::notFound);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductView get(long id) {
        Product p = active(id);
        return new ProductView(p.getId(), p.getSupplierId(), p.getSupplierName(), p.getNameKk(), p.getNameRu(),
                p.getUnit().name(), p.getMinOrderQty(), p.getRetailReferencePrice(), p.getSocialDiscountPct());
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal unitPriceFor(long id, BigDecimal totalQty) { return active(id).priceFor(totalQty); }

    @Override
    public void takeStock(long id, BigDecimal qty) {
        if (products.take(id, qty) == 0) throw ApiException.conflict("STOCK");
    }

    @Override
    public void returnStock(long id, BigDecimal qty) { products.give(id, qty); }
}
