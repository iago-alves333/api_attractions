package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {
    @Override
    @EntityGraph(attributePaths = {"tourist", "attraction", "slot"})
    Optional<Reservation> findById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r JOIN FETCH r.tourist JOIN FETCH r.attraction LEFT JOIN FETCH r.slot WHERE r.id = :id")
    Optional<Reservation> findByIdWithLock(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"tourist", "attraction", "slot"})
    Page<Reservation> findAllByTouristId(UUID touristId, Pageable pageable);

    @EntityGraph(attributePaths = {"tourist", "attraction", "slot"})
    Page<Reservation> findAllByAttractionGuideId(UUID guideId, Pageable pageable);

    @EntityGraph(attributePaths = {"tourist", "attraction", "slot"})
    Page<Reservation> findAllByAttractionId(UUID attractionId, Pageable pageable);

    boolean existsByTouristAndAttractionAndStatus(User tourist, Attraction attraction, Status status);

    boolean existsByTouristIdAndSlotIdAndStatus(UUID touristId, UUID slotId, Status status);

    long countByAttractionIdAndStatusInAndReservedForBetween(UUID attractionId, Collection<Status> statuses, LocalDateTime start, LocalDateTime end);

    @Query(value = """
            SELECT * FROM reservations
            WHERE status = 'PENDING_PAYMENT'
              AND expires_at IS NOT NULL
              AND expires_at <= :now
            ORDER BY expires_at ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Reservation> findExpiredPendingPaymentForUpdate(
            @Param("now") LocalDateTime now,
            @Param("batchSize") int batchSize
    );

    List<Reservation> findBySlotIdAndStatusIn(UUID slotId, Collection<Status> statuses);

    @Query("SELECT COALESCE(SUM(r.totalAmount), 0) FROM Reservation r WHERE r.attraction.guide.id = :guideId AND r.status = :status")
    BigDecimal sumTotalAmountByGuideIdAndStatus(@Param("guideId") UUID guideId, @Param("status") Status status);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.attraction.guide.id = :guideId")
    long countByGuideId(@Param("guideId") UUID guideId);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.attraction.guide.id = :guideId AND r.status = :status")
    long countByGuideIdAndStatus(@Param("guideId") UUID guideId, @Param("status") Status status);
}