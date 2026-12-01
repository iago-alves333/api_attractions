package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.AttractionSlotRequestDTO;
import br.ufpb.iago.backend.dto.AttractionSlotResponseDTO;
import br.ufpb.iago.backend.dto.BatchSlotRequestDTO;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.SlotStatus;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttractionSlotServiceTest {

    @Mock
    private AttractionRepository attractionRepository;

    @Mock
    private AttractionSlotRepository slotRepository;

    @InjectMocks
    private AttractionSlotService slotService;

    private User guide;
    private Attraction attraction;

    @BeforeEach
    void setUp() {
        guide = new User();
        guide.setId(UUID.randomUUID());
        guide.setName("Guia Teste");

        attraction = new Attraction();
        attraction.setId(UUID.randomUUID());
        attraction.setTitle("Passeio de Buggy");
        attraction.setPrice(new BigDecimal("150.00"));
        attraction.setGuide(guide);
    }

    @Test
    @DisplayName("Deve criar horário avulso com preço efetivo herdado da atração")
    void createSingleSlot() {
        LocalDateTime start = LocalDateTime.now().plusDays(2).withHour(9).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime end = start.plusHours(2);
        AttractionSlotRequestDTO dto = new AttractionSlotRequestDTO(start, end, 10, null);

        when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
        when(slotRepository.existsByAttractionIdAndStartAt(attraction.getId(), start)).thenReturn(false);
        when(slotRepository.save(any(AttractionSlot.class))).thenAnswer(inv -> {
            AttractionSlot s = inv.getArgument(0);
            s.setId(UUID.randomUUID());
            return s;
        });

        AttractionSlotResponseDTO res = slotService.create(attraction.getId(), dto, guide.getId(), false);

        assertThat(res.capacity()).isEqualTo(10);
        assertThat(res.remainingSpots()).isEqualTo(10);
        assertThat(res.effectivePrice()).isEqualByComparingTo("150.00");
        assertThat(res.status()).isEqualTo(SlotStatus.OPEN);
    }

    @Test
    @DisplayName("Deve bloquear criação de horário por outro guia")
    void createSlotForbiddenForAnotherGuide() {
        LocalDateTime start = LocalDateTime.now().plusDays(2);
        AttractionSlotRequestDTO dto = new AttractionSlotRequestDTO(start, start.plusHours(2), 10, null);

        when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));

        assertThatThrownBy(() -> slotService.create(attraction.getId(), dto, UUID.randomUUID(), false))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Deve gerar horários em lote ignorando duplicados existentes")
    void createBatchSkipsExistingSlots() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        DayOfWeek day = tomorrow.getDayOfWeek();
        LocalTime t1 = LocalTime.of(9, 0);
        LocalTime t2 = LocalTime.of(14, 0);

        BatchSlotRequestDTO dto = new BatchSlotRequestDTO(
                tomorrow,
                tomorrow,
                Set.of(day),
                List.of(t1, t2),
                120,
                8,
                new BigDecimal("180.00")
        );

        when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
        when(slotRepository.existsByAttractionIdAndStartAt(attraction.getId(), LocalDateTime.of(tomorrow, t1)))
                .thenReturn(true);
        when(slotRepository.existsByAttractionIdAndStartAt(attraction.getId(), LocalDateTime.of(tomorrow, t2)))
                .thenReturn(false);
        when(slotRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<AttractionSlot> list = inv.getArgument(0);
            list.forEach(s -> s.setId(UUID.randomUUID()));
            return list;
        });

        List<AttractionSlotResponseDTO> created = slotService.createBatch(attraction.getId(), dto, guide.getId(), false);

        assertThat(created).hasSize(1);
        assertThat(created.get(0).startAt()).isEqualTo(LocalDateTime.of(tomorrow, t2));
        assertThat(created.get(0).effectivePrice()).isEqualByComparingTo("180.00");
    }

    @Test
    @DisplayName("Deve rejeitar lote com intervalo maior que 90 dias")
    void createBatchRejectsExcessiveRange() {
        LocalDate start = LocalDate.now().plusDays(1);
        BatchSlotRequestDTO dto = new BatchSlotRequestDTO(
                start,
                start.plusDays(91),
                Set.of(DayOfWeek.MONDAY),
                List.of(LocalTime.of(9, 0)),
                60,
                10,
                null
        );

        when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));

        assertThatThrownBy(() -> slotService.createBatch(attraction.getId(), dto, guide.getId(), false))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Deve cancelar horário aberto")
    void cancelSlot() {
        AttractionSlot slot = new AttractionSlot();
        slot.setId(UUID.randomUUID());
        slot.setAttraction(attraction);
        slot.setStartAt(LocalDateTime.now().plusDays(3));
        slot.setEndAt(LocalDateTime.now().plusDays(3).plusHours(2));
        slot.setCapacity(10);
        slot.setStatus(SlotStatus.OPEN);

        when(attractionRepository.findById(attraction.getId())).thenReturn(Optional.of(attraction));
        when(slotRepository.findByIdWithLock(slot.getId())).thenReturn(Optional.of(slot));
        when(slotRepository.save(slot)).thenReturn(slot);

        AttractionSlotResponseDTO cancelled = slotService.cancel(attraction.getId(), slot.getId(), guide.getId(), false);

        assertThat(cancelled.status()).isEqualTo(SlotStatus.CANCELLED);
    }
}
