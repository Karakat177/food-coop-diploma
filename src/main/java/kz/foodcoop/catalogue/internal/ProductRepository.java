package kz.foodcoop.catalogue.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;

interface ProductRepository extends JpaRepository<Product, Long> {
    /** FR-08: socially significant products come first. {@code q} is a lower-case LIKE pattern. */
    @Query("""
            select p from Product p where p.active
              and (lower(p.nameRu) like :q escape '\\' or lower(p.nameKk) like :q escape '\\')
              and (:category is null or p.category = :category)
              and (:supplierId is null or p.supplierId = :supplierId)
              and (:maxPrice is null or p.wholesalePrice <= :maxPrice)
              and (:ssfpOnly = false or p.ssfp)
            order by p.ssfp desc, p.nameRu, p.id""")
    Page<Product> search(String q, String category, Long supplierId, BigDecimal maxPrice, boolean ssfpOnly, Pageable page);

    Page<Product> findBySupplierIdOrderByIdDesc(long supplierId, Pageable page);

    // changed directly in the database, so two pools cannot take the same goods
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("update Product p set p.availableQty = p.availableQty - :qty where p.id = :id and p.active and p.availableQty >= :qty")
    int take(long id, BigDecimal qty);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("update Product p set p.availableQty = p.availableQty + :qty where p.id = :id")
    int give(long id, BigDecimal qty);
}
