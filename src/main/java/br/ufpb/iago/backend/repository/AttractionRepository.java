package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.Attraction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface AttractionRepository extends JpaRepository<Attraction, UUID> {

    @Override
    @EntityGraph(attributePaths = {"guide"})
    Page<Attraction> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"guide"})
    Page<Attraction> findAllByGuideId(UUID guideId, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"guide"})
    Optional<Attraction> findById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Attraction a WHERE a.id = :id")
    Optional<Attraction> findByIdWithLock(@Param("id") UUID id);

    // 1. Busca por proximidade ordenada pela menor distância
    @Query(value = """
            SELECT * FROM attractions a 
            WHERE ST_DWithin(
                CAST(a.location AS geography), 
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography), 
                :radiusInMeters
            )
            ORDER BY ST_Distance(
                CAST(a.location AS geography),
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography)
            ) ASC
            """,
            countQuery = """
            SELECT count(*) FROM attractions a 
            WHERE ST_DWithin(
                CAST(a.location AS geography), 
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography), 
                :radiusInMeters
            )
            """,
            nativeQuery = true)
    Page<Attraction> findNearby(
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("radiusInMeters") double radiusInMeters,
            Pageable pageable
    );

    // 2. Busca combinada (Texto ILIKE + Proximidade ordenada)
    @Query(value = """
            SELECT * FROM attractions a 
            WHERE (a.title ILIKE CONCAT('%', :keyword, '%') OR a.description ILIKE CONCAT('%', :keyword, '%'))
            AND ST_DWithin(
                CAST(a.location AS geography), 
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography), 
                :radiusInMeters
            )
            ORDER BY ST_Distance(
                CAST(a.location AS geography),
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography)
            ) ASC
            """,
            countQuery = """
            SELECT count(*) FROM attractions a 
            WHERE (a.title ILIKE CONCAT('%', :keyword, '%') OR a.description ILIKE CONCAT('%', :keyword, '%'))
            AND ST_DWithin(
                CAST(a.location AS geography), 
                CAST(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326) AS geography), 
                :radiusInMeters
            )
            """,
            nativeQuery = true)
    Page<Attraction> searchByKeywordAndLocation(
            @Param("keyword") String keyword,
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("radiusInMeters") double radiusInMeters,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"guide"})
    Page<Attraction> findByTitleContainingIgnoreCase(String title, Pageable pageable);

    @Query("""
            SELECT CASE WHEN (
                EXISTS (SELECT 1 FROM Reservation r WHERE r.attraction.id = :attractionId) OR
                EXISTS (SELECT 1 FROM Review rv WHERE rv.attraction.id = :attractionId) OR
                EXISTS (SELECT 1 FROM AttractionSlot s WHERE s.attraction.id = :attractionId)
            ) THEN true ELSE false END
            """)
    boolean hasLinkedRecords(@Param("attractionId") UUID attractionId);
}