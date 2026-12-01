package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.AttractionSlot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttractionSlotRepository extends JpaRepository<AttractionSlot, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM AttractionSlot s JOIN FETCH s.attraction a JOIN FETCH a.guide WHERE s.id = :id")
    Optional<AttractionSlot> findByIdWithLock(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"attraction"})
    List<AttractionSlot> findByAttractionIdAndStartAtBetweenOrderByStartAtAsc(
            UUID attractionId,
            LocalDateTime from,
            LocalDateTime to
    );

    @EntityGraph(attributePaths = {"attraction"})
    List<AttractionSlot> findByAttractionIdAndStartAtGreaterThanEqualOrderByStartAtAsc(
            UUID attractionId,
            LocalDateTime from
    );

    boolean existsByAttractionIdAndStartAt(UUID attractionId, LocalDateTime startAt);
}
