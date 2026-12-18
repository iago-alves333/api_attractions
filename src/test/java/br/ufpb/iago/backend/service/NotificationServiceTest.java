package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.NotificationPreferenceDTO;
import br.ufpb.iago.backend.dto.UpdateNotificationPreferenceDTO;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.NotificationLog;
import br.ufpb.iago.backend.model.NotificationPreference;
import br.ufpb.iago.backend.model.NotificationStatus;
import br.ufpb.iago.backend.notification.NotificationMessage;
import br.ufpb.iago.backend.notification.NotificationSender;
import br.ufpb.iago.backend.notification.ReservationDomainEvent;
import br.ufpb.iago.backend.repository.NotificationLogRepository;
import br.ufpb.iago.backend.repository.NotificationPreferenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationPreferenceRepository preferenceRepository;

    @Mock
    private NotificationLogRepository logRepository;

    @Mock
    private NotificationSender notificationSender;

    @Mock
    private ProMetrics proMetrics;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(preferenceRepository, logRepository, notificationSender);
        notificationService.setProMetrics(proMetrics);
    }

    @Test
    @DisplayName("Deve retornar preferências default (true) quando usuário ainda não possui registro")
    void getPreferencesReturnsDefaultsWhenMissing() {
        UUID userId = UUID.randomUUID();
        when(preferenceRepository.findById(userId)).thenReturn(Optional.empty());

        NotificationPreferenceDTO dto = notificationService.getPreferences(userId);

        assertThat(dto.emailBookingConfirmed()).isTrue();
        assertThat(dto.emailPaymentUpdates()).isTrue();
        assertThat(dto.emailCancellations()).isTrue();
        assertThat(dto.updatedAt()).isNull();
    }

    @Test
    @DisplayName("Deve atualizar preferências persistindo alterações")
    void updatePreferencesSavesChanges() {
        UUID userId = UUID.randomUUID();
        when(preferenceRepository.findById(userId)).thenReturn(Optional.empty());
        when(preferenceRepository.save(any(NotificationPreference.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        NotificationPreferenceDTO result = notificationService.updatePreferences(
                userId, new UpdateNotificationPreferenceDTO(false, true, false));

        assertThat(result.emailBookingConfirmed()).isFalse();
        assertThat(result.emailPaymentUpdates()).isTrue();
        assertThat(result.emailCancellations()).isFalse();
    }

    @Test
    @DisplayName("Deve enviar notificação e registrar status SENT quando preferência estiver ativa")
    void handleReservationEventSendsWhenEnabled() {
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        ReservationDomainEvent event = new ReservationDomainEvent(
                reservationId, userId, "turista@example.com", "Ana", "Farol", "PAYMENT_APPROVED", null);

        when(preferenceRepository.findById(userId)).thenReturn(Optional.empty());
        when(notificationSender.providerName()).thenReturn("mock");
        when(notificationSender.send(any(NotificationMessage.class)))
                .thenReturn(new NotificationSender.SendResult(true, null));

        notificationService.handleReservationEvent(event);

        verify(notificationSender).send(any(NotificationMessage.class));
        ArgumentCaptor<NotificationLog> captor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(logRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(captor.getValue().getRecipient()).isEqualTo("turista@example.com");
        assertThat(captor.getValue().getProvider()).isEqualTo("mock");
        verify(proMetrics).recordNotification("SENT", "EMAIL");
    }

    @Test
    @DisplayName("Deve registrar SKIPPED_BY_PREFERENCE e não chamar sender quando preferência estiver desativada")
    void handleReservationEventSkipsWhenOptedOut() {
        UUID userId = UUID.randomUUID();
        NotificationPreference pref = new NotificationPreference();
        pref.setUserId(userId);
        pref.setEmailBookingConfirmed(false);
        pref.setEmailPaymentUpdates(true);
        pref.setEmailCancellations(true);

        ReservationDomainEvent event = new ReservationDomainEvent(
                UUID.randomUUID(), userId, "turista@example.com", "Ana", "Trilha", "RESERVATION_CONFIRMED", null);

        when(preferenceRepository.findById(userId)).thenReturn(Optional.of(pref));
        when(notificationSender.providerName()).thenReturn("mock");

        notificationService.handleReservationEvent(event);

        verify(notificationSender, never()).send(any(NotificationMessage.class));
        ArgumentCaptor<NotificationLog> captor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(logRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(NotificationStatus.SKIPPED_BY_PREFERENCE);
        verify(proMetrics).recordNotification("SKIPPED_BY_PREFERENCE", "EMAIL");
    }

    @Test
    @DisplayName("Deve registrar FAILED sem propagar exceção quando sender lançar erro")
    void handleReservationEventRecordsFailedWithoutThrowing() {
        UUID userId = UUID.randomUUID();
        ReservationDomainEvent event = new ReservationDomainEvent(
                UUID.randomUUID(), userId, "turista@example.com", "Ana", "Praia", "CANCELLED_BY_TOURIST", "Imprevisto");

        when(preferenceRepository.findById(userId)).thenReturn(Optional.empty());
        when(notificationSender.providerName()).thenReturn("mock");
        when(notificationSender.send(any(NotificationMessage.class)))
                .thenThrow(new RuntimeException("SMTP offline"));

        notificationService.handleReservationEvent(event);

        ArgumentCaptor<NotificationLog> captor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(logRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(NotificationStatus.FAILED);
        verify(proMetrics).recordNotification("FAILED", "EMAIL");
    }

    @Test
    @DisplayName("Deve ignorar eventos não mapeados como HOLD_CREATED")
    void handleReservationEventIgnoresUnmappedEvents() {
        ReservationDomainEvent event = new ReservationDomainEvent(
                UUID.randomUUID(), UUID.randomUUID(), "turista@example.com", "Ana", "Praia", "HOLD_CREATED", null);

        notificationService.handleReservationEvent(event);

        verify(notificationSender, never()).send(any(NotificationMessage.class));
        verify(logRepository, never()).save(any(NotificationLog.class));
    }
}
