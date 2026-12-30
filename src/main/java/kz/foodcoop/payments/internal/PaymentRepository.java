package kz.foodcoop.payments.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByParticipationId(long participationId);
    List<Payment> findByParticipationIdIn(Collection<Long> ids);
    Optional<Payment> findByProviderRef(String providerRef);

    /** Only the id, so that the entity is loaded later, under the lock. */
    @Query("select p.poolId from Payment p where p.providerRef = :ref")
    Optional<Long> poolIdOf(String ref);
}
