package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.ReservationRequestDTO;
import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.exception.*;
import br.ufpb.iago.backend.mapper.ReservationMapper;
import br.ufpb.iago.backend.model.*;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private AttractionRepository attractionRepository;

    @Mock
    private AttractionSlotRepository slotRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ReservationAuditService auditService;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private PaymentService paymentService;

    @org.mockito.Spy
    private ReservationMapper reservationMapper = org.mapstruct.factory.Mappers.getMapper(ReservationMapper.class);

    private ReservationService reservationService;

    private User tourist;
    private User guide;
    private User anotherUser;
    private Attraction attraction;
    private Reservation reservation;

    @BeforeEach
    void setUp() {
        reservationService = new ReservationService(
                reservationRepository,
                attractionRepository,
                slotRepository,
                userRepository,
                reservationMapper,
                auditService,
                idempotencyService,
                paymentService,
                15L,
                24L
        );

        tourist = new User();
        tourist.setId(UUID.randomUUID());
        tourist.setEmail("tourist@example.com");
        tourist.setRole(Role.TOURIST);

        guide = new User();
        guide.setId(UUID.randomUUID());
        guide.setEmail("guide@example.com");
        guide.setRole(Role.GUIDE);

        anotherUser = new User();
        anotherUser.setId(UUID.randomUUID());
        anotherUser.setEmail("another@example.com");
        anotherUser.setRole(Role.TOURIST);

        attraction = new Attraction();
        attraction.setId(UUID.randomUUID());
        attraction.setTitle("Praia");
        attraction.setGuide(guide);
        attraction.setAvailableSpots(3);

        reservation = new Reservation();
        reservation.setId(UUID.randomUUID());
        reservation.setAttraction(attraction);
        reservation.setTourist(tourist);
        reservation.setReservedFor(LocalDateTime.now().plusDays(1));
        reservation.setStatus(Status.PENDING);
    }

    private ReservationRequestDTO createReservationRequestDTO(UUID attractionId, LocalDateTime reservedFor) {
        return new ReservationRequestDTO(attractionId, reservedFor);
    }

    private Reservation createSavedReservation() {
        Reservation saved = new Reservation();
        saved.setId(UUID.randomUUID());
        saved.setTourist(tourist);
        saved.setAttraction(attraction);
        saved.setReservedFor(LocalDateTime.now().plusDays(2));
        saved.setStatus(Status.PENDING);
        return saved;
    }

    @Nested
    @DisplayName("create()")
    class CreateTests {

        @Test
        @DisplayName("deve criar reserva com sucesso")
        void create_comDadosValidos_criaReserva() {
            UUID touristId = tourist.getId();
            LocalDateTime reservedFor = LocalDateTime.now().plusDays(2);
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), reservedFor);

            when(userRepository.findById(touristId)).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(any(), any(), any(), any())).thenReturn(0L);
            when(reservationRepository.existsByTouristAndAttractionAndStatus(tourist, attraction, Status.PENDING)).thenReturn(false);
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> {
                Reservation saved = invocation.getArgument(0);
                saved.setId(UUID.randomUUID());
                return saved;
            });

            ReservationResponseDTO result = reservationService.create(dto, touristId);

            assertNotNull(result);
            assertEquals(touristId, result.touristId());
            assertEquals(attraction.getId(), result.attractionId());
            assertEquals(Status.PENDING, result.status());
            assertEquals(reservedFor, result.reservedFor());
            verify(attractionRepository).findByIdWithLock(attraction.getId());
            verify(reservationRepository).save(any(Reservation.class));
            verify(attractionRepository, never()).save(any());
        }

        @Test
        @DisplayName("deve lançar ReservationDateInPastException quando a data já passou")
        void create_comDataNoPassado_lancaException() {
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), LocalDateTime.now().minusDays(1));

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));

            assertThrows(ReservationDateInPastException.class, () -> reservationService.create(dto, tourist.getId()));
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("deve lançar NoAvailableSpotsException quando não há vagas no dia")
        void create_semVagas_lancaException() {
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), LocalDateTime.now().plusDays(1));
            attraction.setAvailableSpots(2);

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(any(), any(), any(), any())).thenReturn(2L);

            assertThrows(NoAvailableSpotsException.class, () -> reservationService.create(dto, tourist.getId()));
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("deve lançar SelfReservationException quando turista é o guia")
        void create_turistaEGuiaDaAtracao_lancaException() {
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), LocalDateTime.now().plusDays(1));

            when(userRepository.findById(guide.getId())).thenReturn(Optional.of(guide));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));

            assertThrows(SelfReservationException.class, () -> reservationService.create(dto, guide.getId()));
        }

        @Test
        @DisplayName("deve lançar DuplicateReservationException quando já existe reserva pendente")
        void create_reservaDuplicada_lancaException() {
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), LocalDateTime.now().plusDays(1));

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.existsByTouristAndAttractionAndStatus(tourist, attraction, Status.PENDING)).thenReturn(true);

            assertThrows(DuplicateReservationException.class, () -> reservationService.create(dto, tourist.getId()));
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("deve adquirir lock pessimista antes de contar vagas e nunca usar findById comum")
        void create_adquireLockAntesDeContarVagas_eNuncaUsaFindByIdComum() {
            LocalDateTime reservedFor = LocalDateTime.now().plusDays(3);
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), reservedFor);

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(any(), any(), any(), any()))
                    .thenReturn(1L);
            when(reservationRepository.existsByTouristAndAttractionAndStatus(tourist, attraction, Status.PENDING))
                    .thenReturn(false);
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> {
                Reservation saved = invocation.getArgument(0);
                saved.setId(UUID.randomUUID());
                return saved;
            });

            reservationService.create(dto, tourist.getId());

            var order = inOrder(attractionRepository, reservationRepository);
            order.verify(attractionRepository).findByIdWithLock(attraction.getId());
            order.verify(reservationRepository).countByAttractionIdAndStatusInAndReservedForBetween(any(), any(), any(), any());
            order.verify(reservationRepository).save(any(Reservation.class));
            verify(attractionRepository, never()).findById(any());
        }

        @Test
        @DisplayName("deve lançar AttractionNotFoundException quando lock não encontra atração")
        void create_atracaoNaoEncontradaComLock_lancaAttractionNotFound() {
            ReservationRequestDTO dto = createReservationRequestDTO(attraction.getId(), LocalDateTime.now().plusDays(1));

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.empty());

            assertThrows(AttractionNotFoundException.class, () -> reservationService.create(dto, tourist.getId()));
            verify(reservationRepository, never()).countByAttractionIdAndStatusInAndReservedForBetween(any(), any(), any(), any());
            verify(reservationRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("findById()")
    class FindByIdTests {

        @Test
        @DisplayName("deve retornar reserva quando o turista é o dono")
        void findById_reservaDoTurista_retornaReserva() {
            reservation.setId(UUID.randomUUID());

            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            ReservationResponseDTO result = reservationService.findById(reservation.getId(), tourist.getId());

            assertNotNull(result);
            assertEquals(reservation.getId(), result.id());
            assertEquals(tourist.getId(), result.touristId());
        }

        @Test
        @DisplayName("deve lançar AccessDeniedException quando turista não é dono da reserva")
        void findById_turistaDiferente_lancaAccessDenied() {
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(AccessDeniedException.class, () -> reservationService.findById(reservation.getId(), anotherUser.getId()));
        }
    }

    @Nested
    @DisplayName("cancel()")
    class CancelTests {

        @Test
        @DisplayName("deve cancelar reserva pendente")
        void cancel_reservaPendende_retornaReservaCancelada() {
            reservation.setStatus(Status.PENDING);

            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

            ReservationResponseDTO result = reservationService.cancel(reservation.getId(), tourist.getId());

            assertEquals(Status.CANCELLED, result.status());
            assertNotNull(reservation.getCancelledAt());
            verify(attractionRepository, never()).save(any());
        }

        @Test
        @DisplayName("deve lançar AccessDeniedException quando usuário não é dono da reserva")
        void cancel_turistaDiferente_lancaAccessDenied() {
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(AccessDeniedException.class, () -> reservationService.cancel(reservation.getId(), anotherUser.getId()));
        }

        @Test
        @DisplayName("deve lançar InvalidReservationStateException para status inválido")
        void cancel_statusInvalido_lancaException() {
            reservation.setStatus(Status.COMPLETED);

            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(InvalidReservationStateException.class, () -> reservationService.cancel(reservation.getId(), tourist.getId()));
        }
    }

    @Nested
    @DisplayName("confirm()")
    class ConfirmTests {

        @Test
        @DisplayName("deve confirmar reserva pendente pelo guia da atração")
        void confirm_reservaPendenteDoGuia_confirmaReserva() {
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

            ReservationResponseDTO result = reservationService.confirm(reservation.getId(), guide.getId());

            assertEquals(Status.CONFIRMED, result.status());
            assertEquals(Status.CONFIRMED, reservation.getStatus());
        }

        @Test
        @DisplayName("deve lançar AccessDeniedException quando guia não é dono da atração")
        void confirm_guiaSemPermissao_lancaAccessDenied() {
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(AccessDeniedException.class, () -> reservationService.confirm(reservation.getId(), anotherUser.getId()));
        }

        @Test
        @DisplayName("deve lançar InvalidReservationStateException quando status não é pendente")
        void confirm_statusInvalido_lancaException() {
            reservation.setStatus(Status.CONFIRMED);
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(InvalidReservationStateException.class, () -> reservationService.confirm(reservation.getId(), guide.getId()));
        }
    }

    @Nested
    @DisplayName("complete()")
    class CompleteTests {

        @Test
        @DisplayName("deve completar reserva confirmada pelo guia")
        void complete_reservaConfirmada_completaReserva() {
            reservation.setStatus(Status.CONFIRMED);
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

            ReservationResponseDTO result = reservationService.complete(reservation.getId(), guide.getId());

            assertEquals(Status.COMPLETED, result.status());
            assertEquals(Status.COMPLETED, reservation.getStatus());
        }

        @Test
        @DisplayName("deve lançar InvalidReservationStateException quando status não é confirmado")
        void complete_statusInvalido_lancaException() {
            reservation.setStatus(Status.PENDING);
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));

            assertThrows(InvalidReservationStateException.class, () -> reservationService.complete(reservation.getId(), guide.getId()));
        }
    }

    @Nested
    @DisplayName("findAllByGuide()")
    class FindAllByGuideTests {

        @Test
        @DisplayName("deve retornar todas as reservas do guia")
        void findAllByGuide_retornaLista() {
            Reservation other = createSavedReservation();
            other.setTourist(anotherUser);
            other.setStatus(Status.CONFIRMED);

            Page<Reservation> page = new PageImpl<>(List.of(reservation, other));
            when(reservationRepository.findAllByAttractionGuideId(eq(guide.getId()), any(Pageable.class))).thenReturn(page);

            Page<ReservationResponseDTO> result = reservationService.findAllByGuide(guide.getId(), Pageable.unpaged());

            assertEquals(2, result.getTotalElements());
            assertEquals(Status.PENDING, result.getContent().get(0).status());
            assertEquals(Status.CONFIRMED, result.getContent().get(1).status());
        }
    }

    @Nested
    @DisplayName("findAllByAttraction()")
    class FindAllByAttractionTests {

        @Test
        @DisplayName("deve retornar reservas da atração quando o guia é o dono")
        void findAllByAttraction_guiaDono_retornaReservas() {
            Reservation other = createSavedReservation();
            other.setTourist(anotherUser);
            other.setStatus(Status.CONFIRMED);

            Page<Reservation> page = new PageImpl<>(List.of(reservation, other));
            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.findAllByAttractionId(eq(attraction.getId()), any(Pageable.class))).thenReturn(page);

            Page<ReservationResponseDTO> result = reservationService.findAllByAttraction(attraction.getId(), guide.getId(), Pageable.unpaged());

            assertEquals(2, result.getTotalElements());
        }

        @Test
        @DisplayName("deve permitir que ADMIN veja reservas de atração de outro guia")
        void findAllByAttraction_admin_retornaReservas() {
            Page<Reservation> page = new PageImpl<>(List.of(reservation));
            when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
            when(reservationRepository.findAllByAttractionId(eq(attraction.getId()), any(Pageable.class))).thenReturn(page);

            Page<ReservationResponseDTO> result = reservationService.findAllByAttraction(attraction.getId(), UUID.randomUUID(), true, Pageable.unpaged());

            assertEquals(1, result.getTotalElements());
        }
    }

    @Nested
    @DisplayName("spotsPerDayIsolation()")
    class SpotsPerDayIsolationTests {

        @Test
        @DisplayName("deve rejeitar reserva em dia lotado mas permitir em outro dia")
        void create_diaLotadoRejeita_outroDiaPermite() {
            LocalDateTime diaLotado = LocalDateTime.now().plusDays(1);
            LocalDateTime outroDia = LocalDateTime.now().plusDays(2);
            attraction.setAvailableSpots(2);

            when(userRepository.findById(tourist.getId())).thenReturn(Optional.of(tourist));
            when(attractionRepository.findByIdWithLock(attraction.getId())).thenReturn(Optional.of(attraction));

            // No dia lotado, count == 2 (lotado)
            when(reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(
                    eq(attraction.getId()), any(), eq(diaLotado.toLocalDate().atStartOfDay()), any()
            )).thenReturn(2L);

            ReservationRequestDTO dtoLotado = createReservationRequestDTO(attraction.getId(), diaLotado);
            assertThrows(NoAvailableSpotsException.class, () -> reservationService.create(dtoLotado, tourist.getId()));

            // No outro dia, count == 0 (livre)
            when(reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(
                    eq(attraction.getId()), any(), eq(outroDia.toLocalDate().atStartOfDay()), any()
            )).thenReturn(0L);
            when(reservationRepository.existsByTouristAndAttractionAndStatus(tourist, attraction, Status.PENDING)).thenReturn(false);
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

            ReservationRequestDTO dtoLivre = createReservationRequestDTO(attraction.getId(), outroDia);
            ReservationResponseDTO result = reservationService.create(dtoLivre, tourist.getId());

            assertNotNull(result);
            assertEquals(outroDia, result.reservedFor());
        }

        @Test
        @DisplayName("deve permitir que ADMIN confirme e complete reserva de qualquer atração")
        void confirmEComplete_comoAdmin_sucesso() {
            reservation.setStatus(Status.PENDING);
            when(reservationRepository.findById(reservation.getId())).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UUID adminId = UUID.randomUUID();
            ReservationResponseDTO confirmed = reservationService.confirm(reservation.getId(), adminId, true);
            assertEquals(Status.CONFIRMED, confirmed.status());

            ReservationResponseDTO completed = reservationService.complete(reservation.getId(), adminId, true);
            assertEquals(Status.COMPLETED, completed.status());
        }
    }
}