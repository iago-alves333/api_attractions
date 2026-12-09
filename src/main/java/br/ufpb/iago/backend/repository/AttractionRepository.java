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

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface AttractionRepository extends JpaRepository<Attraction, UUID> {

    interface AttractionSummaryProjection {
        UUID getId();
        UUID getGuideId();
        String getGuideName();
        String getTitle();
        String getDescription();
        BigDecimal getPrice();
        int getAvailableSpots();
        double getLatitude();
        double getLongitude();
        double getRatingAverage();
        int getReviewCount();
    }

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

    // 1. Busca por proximidade ordenada pela menor distância (projeção direta sem N+1)
    @Query(value = """
            SELECT a.id AS id,
                   a.guide_id AS guideId,
                   u.name AS guideName,
                   a.title AS title,
                   a.description AS description,
                   a.price AS price,
                   a.available_spots AS availableSpots,
                   ST_Y(a.location) AS latitude,
                   ST_X(a.location) AS longitude,
                   a.rating_average AS ratingAverage,
                   a.review_count AS reviewCount
            FROM attractions a
            INNER JOIN users u ON u.id = a.guide_id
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
    Page<AttractionSummaryProjection> findNearby(
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("radiusInMeters") double radiusInMeters,
            Pageable pageable
    );

    // 2. Busca combinada (Texto ILIKE + Proximidade ordenada, projeção direta sem N+1)
    @Query(value = """
            SELECT a.id AS id,
                   a.guide_id AS guideId,
                   u.name AS guideName,
                   a.title AS title,
                   a.description AS description,
                   a.price AS price,
                   a.available_spots AS availableSpots,
                   ST_Y(a.location) AS latitude,
                   ST_X(a.location) AS longitude,
                   a.rating_average AS ratingAverage,
                   a.review_count AS reviewCount
            FROM attractions a
            INNER JOIN users u ON u.id = a.guide_id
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
    Page<AttractionSummaryProjection> searchByKeywordAndLocation(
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