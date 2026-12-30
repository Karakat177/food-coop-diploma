package kz.foodcoop.pools.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

interface PickupPointRepository extends JpaRepository<PickupPoint, Long> {}

interface PoolRepository extends JpaRepository<Pool, Long> {}

interface ParticipationRepository extends JpaRepository<Participation, Long> {
    List<Participation> findByPoolIdOrderById(long poolId);
    List<Participation> findByPoolIdAndStatusIn(long poolId, Collection<Participation.Status> statuses);
    List<Participation> findByFamilyIdOrderByIdDesc(long familyId);
    Optional<Participation> findByPickupToken(String token);
    boolean existsByPoolIdAndFamilyIdAndStatusIn(long poolId, long familyId, Collection<Participation.Status> statuses);

    @Query("select p.poolId from Participation p where p.id = :id")
    Optional<Long> poolIdOf(long id);

    @Query("select p.poolId from Participation p where p.pickupToken = :token")
    Optional<Long> poolIdOfToken(String token);
}
