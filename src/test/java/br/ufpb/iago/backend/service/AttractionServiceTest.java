package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.mapper.AttractionMapper;
import br.ufpb.iago.backend.dto.AttractionRequestDTO;
import br.ufpb.iago.backend.dto.AttractionResponseDTO;
import br.ufpb.iago.backend.dto.PageDTO;
import br.ufpb.iago.backend.exception.AttractionNotFoundException;
import br.ufpb.iago.backend.exception.GuideNotFoundException;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AttractionServiceTest {

    @Mock
    private AttractionRepository attractionRepository;

    @Mock
    private UserRepository userRepository;

    @org.mockito.Spy
    private AttractionMapper attractionMapper = org.mapstruct.factory.Mappers.getMapper(AttractionMapper.class);

    @InjectMocks
    private AttractionService attractionService;

    private User guide;
    private Attraction attraction;
    private GeometryFactory geometryFactory;

    @BeforeEach
    void setUp() {
        geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

        guide = new User();
        guide.setId(UUID.randomUUID());
        guide.setName("Guia");
        guide.setRole(Role.GUIDE);

        attraction = new Attraction();
        attraction.setId(UUID.randomUUID());
        attraction.setTitle("Praia");
        attraction.setDescription("Praia bonita");
        attraction.setPrice(new BigDecimal("50.00"));
        attraction.setAvailableSpots(10);
        attraction.setGuide(guide);
        attraction.setLocation(geometryFactory.createPoint(new Coordinate(-34.8, -7.1)));
        attraction.setRatingAverage(4.5);
        attraction.setReviewCount(2);
    }

    private AttractionRequestDTO createRequestDTO() {
        return new AttractionRequestDTO("Nova Atração", "Descrição", new BigDecimal("100.00"), 20, -7.1, -34.8);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // CREATE
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("create()")
    class CreateTests {

        @Test
        @DisplayName("Deve criar atração com sucesso")
        void create_sucesso() {
            AttractionRequestDTO dto = createRequestDTO();
            UUID guideId = guide.getId();

            when(userRepository.findById(guideId)).thenReturn(Optional.of(guide));
            when(attractionRepository.save(any(Attraction.class))).thenAnswer(i -> {
                Attraction saved = i.getArgument(0);
                saved.setId(UUID.randomUUID());
                return saved;
            });

            AttractionResponseDTO result = attractionService.create(dto, guideId);

            assertNotNull(result);
            assertEquals(dto.title(), result.title());
            assertEquals(dto.price(), result.price());
            verify(attractionRepository).save(any(Attraction.class));
        }

        @Test
        @DisplayName("Deve lançar GuideNotFoundException se guia não existir")
        void create_guiaNaoExiste_lancaExcecao() {
            AttractionRequestDTO dto = createRequestDTO();
            UUID guideId = UUID.randomUUID();

            when(userRepository.findById(guideId)).thenReturn(Optional.empty());

            assertThrows(GuideNotFoundException.class, () -> attractionService.create(dto, guideId));
            verify(attractionRepository, never()).save(any());
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // READ (findAll, findById)
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Read methods")
    class ReadTests {

        @Test
        @DisplayName("findAll() deve retornar Page de atrações")
        void findAll_sucesso() {
            PageRequest pageable = PageRequest.of(0, 10);
            Page<Attraction> page = new PageImpl<>(List.of(attraction));

            when(attractionRepository.findAll(pageable)).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.findAll(pageable);

            assertEquals(1, result.totalElements());
            assertEquals(attraction.getId(), result.content().get(0).id());
        }

        @Test
        @DisplayName("findById() deve retornar atração quando existir")
        void findById_sucesso() {
            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));

            AttractionResponseDTO result = attractionService.findById(attraction.getId());

            assertNotNull(result);
            assertEquals(attraction.getId(), result.id());
        }

        @Test
        @DisplayName("findById() deve lançar AttractionNotFoundException quando não existir")
        void findById_naoEncontrada_lancaExcecao() {
            UUID id = UUID.randomUUID();
            when(attractionRepository.findById(id)).thenReturn(Optional.empty());

            assertThrows(AttractionNotFoundException.class, () -> attractionService.findById(id));
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // UPDATE
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("update()")
    class UpdateTests {

        @Test
        @DisplayName("Deve atualizar atração com sucesso")
        void update_sucesso() {
            AttractionRequestDTO dto = createRequestDTO();
            UUID guideId = guide.getId();

            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
            when(attractionRepository.save(any(Attraction.class))).thenAnswer(i -> i.getArgument(0));

            AttractionResponseDTO result = attractionService.update(attraction.getId(), dto, guideId);

            assertNotNull(result);
            assertEquals(dto.title(), result.title());
            assertEquals(dto.price(), result.price());
        }

        @Test
        @DisplayName("Deve lançar AccessDeniedException se outro guia tentar editar")
        void update_outroGuia_lancaExcecao() {
            AttractionRequestDTO dto = createRequestDTO();
            UUID outroGuiaId = UUID.randomUUID();

            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));

            assertThrows(AccessDeniedException.class, () -> attractionService.update(attraction.getId(), dto, outroGuiaId));
            verify(attractionRepository, never()).save(any());
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // DELETE
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("delete()")
    class DeleteTests {

        @Test
        @DisplayName("Deve deletar atração com sucesso")
        void delete_sucesso() {
            UUID guideId = guide.getId();

            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
            when(attractionRepository.hasLinkedRecords(attraction.getId())).thenReturn(false);

            assertDoesNotThrow(() -> attractionService.delete(attraction.getId(), guideId));
            verify(attractionRepository).delete(attraction);
        }

        @Test
        @DisplayName("Deve lançar BusinessException se a atração possuir reservas ou avaliações vinculadas")
        void delete_comRegistrosVinculados_lancaExcecao() {
            UUID guideId = guide.getId();

            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
            when(attractionRepository.hasLinkedRecords(attraction.getId())).thenReturn(true);

            assertThrows(br.ufpb.iago.backend.exception.BusinessException.class,
                    () -> attractionService.delete(attraction.getId(), guideId));
            verify(attractionRepository, never()).delete(any());
        }

        @Test
        @DisplayName("Deve lançar AccessDeniedException se outro guia tentar deletar")
        void delete_outroGuia_lancaExcecao() {
            UUID outroGuiaId = UUID.randomUUID();

            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));

            assertThrows(AccessDeniedException.class, () -> attractionService.delete(attraction.getId(), outroGuiaId));
            verify(attractionRepository, never()).delete(any());
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // SEARCH
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Search methods")
    class SearchTests {

        @Test
        @DisplayName("searchByTitle() deve retornar lista")
        void searchByTitle_sucesso() {
            Page<Attraction> page = new PageImpl<>(List.of(attraction));
            when(attractionRepository.findByTitleContainingIgnoreCase(eq("Praia"), any(Pageable.class))).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.searchByTitle("Praia", Pageable.unpaged());

            assertEquals(1, result.totalElements());
            assertEquals("Praia", result.content().get(0).title());
        }

        private AttractionRepository.AttractionSummaryProjection toProjection(Attraction a) {
            AttractionRepository.AttractionSummaryProjection p = mock(AttractionRepository.AttractionSummaryProjection.class);
            lenient().when(p.getId()).thenReturn(a.getId());
            lenient().when(p.getGuideId()).thenReturn(a.getGuide().getId());
            lenient().when(p.getGuideName()).thenReturn(a.getGuide().getName());
            lenient().when(p.getTitle()).thenReturn(a.getTitle());
            lenient().when(p.getDescription()).thenReturn(a.getDescription());
            lenient().when(p.getPrice()).thenReturn(a.getPrice());
            lenient().when(p.getAvailableSpots()).thenReturn(a.getAvailableSpots());
            lenient().when(p.getLatitude()).thenReturn(-7.1);
            lenient().when(p.getLongitude()).thenReturn(-34.8);
            lenient().when(p.getRatingAverage()).thenReturn(a.getRatingAverage());
            lenient().when(p.getReviewCount()).thenReturn(a.getReviewCount());
            return p;
        }

        @Test
        @DisplayName("getNearbyAttractions() deve usar o raio default se raio for negativo ou zero")
        void getNearbyAttractions_usaDefaultRadius() {
            double defaultRadiusMeters = 50.0 * 1000;
            Page<AttractionRepository.AttractionSummaryProjection> page = new PageImpl<>(List.of(toProjection(attraction)));
            when(attractionRepository.findNearby(eq(-7.1), eq(-34.8), eq(defaultRadiusMeters), any(Pageable.class))).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.getNearbyAttractions(-7.1, -34.8, 0, Pageable.unpaged());

            assertEquals(1, result.totalElements());
            verify(attractionRepository).findNearby(eq(-7.1), eq(-34.8), eq(defaultRadiusMeters), any(Pageable.class));
        }

        @Test
        @DisplayName("getNearbyAttractions() deve usar o raio fornecido")
        void getNearbyAttractions_usaRaioFornecido() {
            double radiusKm = 10.0;
            double radiusMeters = 10.0 * 1000;
            Page<AttractionRepository.AttractionSummaryProjection> page = new PageImpl<>(List.of(toProjection(attraction)));
            when(attractionRepository.findNearby(eq(-7.1), eq(-34.8), eq(radiusMeters), any(Pageable.class))).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.getNearbyAttractions(-7.1, -34.8, radiusKm, Pageable.unpaged());

            assertEquals(1, result.totalElements());
            verify(attractionRepository).findNearby(eq(-7.1), eq(-34.8), eq(radiusMeters), any(Pageable.class));
        }

        @Test
        @DisplayName("searchAttractions() deve buscar por termo e raio")
        void searchAttractions_sucesso() {
            double radiusMeters = 20.0 * 1000;
            Page<AttractionRepository.AttractionSummaryProjection> page = new PageImpl<>(List.of(toProjection(attraction)));
            when(attractionRepository.searchByKeywordAndLocation(eq("Praia"), eq(-7.1), eq(-34.8), eq(radiusMeters), any(Pageable.class))).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.searchAttractions("Praia", -7.1, -34.8, 20.0, Pageable.unpaged());

            assertEquals(1, result.totalElements());
            verify(attractionRepository).searchByKeywordAndLocation(eq("Praia"), eq(-7.1), eq(-34.8), eq(radiusMeters), any(Pageable.class));
        }

        @Test
        @DisplayName("findAll(guideId, pageable) deve filtrar por guia quando guideId é informado")
        void findAll_comGuideId_chamaFindAllByGuideId() {
            Pageable pageable = PageRequest.of(0, 10);
            Page<Attraction> page = new PageImpl<>(List.of(attraction));
            when(attractionRepository.findAllByGuideId(guide.getId(), pageable)).thenReturn(page);

            PageDTO<AttractionResponseDTO> result = attractionService.findAll(guide.getId(), pageable);

            assertEquals(1, result.totalElements());
            verify(attractionRepository).findAllByGuideId(guide.getId(), pageable);
            verify(attractionRepository, never()).findAll(any(Pageable.class));
        }

        @Test
        @DisplayName("getNearbyAttractions() e searchAttractions() devem remover Sort arbitrário antes da query nativa")
        void spatialQueries_removemSortDoPageable() {
            Pageable sorted = PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("ratingAverage").descending());
            Pageable expectedUnsorted = PageRequest.of(0, 10);
            Page<AttractionRepository.AttractionSummaryProjection> page = new PageImpl<>(List.of(toProjection(attraction)));

            when(attractionRepository.findNearby(eq(-7.1), eq(-34.8), eq(10000.0), eq(expectedUnsorted))).thenReturn(page);
            when(attractionRepository.searchByKeywordAndLocation(eq("Praia"), eq(-7.1), eq(-34.8), eq(10000.0), eq(expectedUnsorted))).thenReturn(page);

            attractionService.getNearbyAttractions(-7.1, -34.8, 10.0, sorted);
            attractionService.searchAttractions("Praia", -7.1, -34.8, 10.0, sorted);

            verify(attractionRepository).findNearby(-7.1, -34.8, 10000.0, expectedUnsorted);
            verify(attractionRepository).searchByKeywordAndLocation("Praia", -7.1, -34.8, 10000.0, expectedUnsorted);
        }
    }

}
