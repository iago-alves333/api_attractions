package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findTopByReservationIdOrderByCreatedAtDesc(UUID reservationId);

    List<Payment> findByReservationIdOrderByCreatedAtDesc(UUID reservationId);

    Optional<Payment> findByProviderPaymentId(String providerPaymentId);

    List<Payment> findByReservationIdAndStatusIn(UUID reservationId, Collection<PaymentStatus> statuses);

    Optional<Payment> findTopByReservationIdAndStatusOrderByCreatedAtDesc(UUID reservationId, PaymentStatus status);

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM Payment p WHERE p.reservation.attraction.guide.id = :guideId AND p.status = :status")
    BigDecimal sumAmountByGuideIdAndStatus(@Param("guideId") UUID guideId, @Param("status") PaymentStatus status);
}
