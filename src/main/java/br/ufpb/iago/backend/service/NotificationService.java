package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.NotificationLogResponseDTO;
import br.ufpb.iago.backend.dto.NotificationPreferenceDTO;
import br.ufpb.iago.backend.dto.UpdateNotificationPreferenceDTO;
import br.ufpb.iago.backend.exception.NotificationDeliveryException;
import br.ufpb.iago.backend.messaging.contract.ReservationEventPayloadV1;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.NotificationChannel;
import br.ufpb.iago.backend.model.NotificationLog;
import br.ufpb.iago.backend.model.NotificationPreference;
import br.ufpb.iago.backend.model.NotificationStatus;
import br.ufpb.iago.backend.notification.NotificationMessage;
import br.ufpb.iago.backend.notification.NotificationSender;
import br.ufpb.iago.backend.notification.ReservationDomainEvent;
import br.ufpb.iago.backend.repository.NotificationLogRepository;
import br.ufpb.iago.backend.repository.NotificationPreferenceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private enum Category {
        BOOKING_CONFIRMED,
        PAYMENT_UPDATES,
        CANCELLATIONS
    }

    private static final Map<String, Category> EVENT_CATEGORIES = Map.of(
            "RESERVATION_CONFIRMED_FREE", Category.BOOKING_CONFIRMED,
            "RESERVATION_CONFIRMED", Category.BOOKING_CONFIRMED,
            "PAYMENT_APPROVED", Category.PAYMENT_UPDATES,
            "PAYMENT_REJECTED", Category.PAYMENT_UPDATES,
            "REFUND_EXECUTED", Category.PAYMENT_UPDATES,
            "LATE_PAYMENT_REFUNDED", Category.PAYMENT_UPDATES,
            "CANCELLED_BY_TOURIST", Category.CANCELLATIONS,
            "CANCELLED_NO_REFUND", Category.CANCELLATIONS,
            "CANCELLED_BY_GUIDE_SLOT", Category.CANCELLATIONS,
            "HOLD_EXPIRED", Category.CANCELLATIONS
    );

    private static final Map<String, String> EVENT_SUBJECTS = Map.of(
            "RESERVATION_CONFIRMED_FREE", "Reserva confirmada",
            "RESERVATION_CONFIRMED", "Reserva confirmada pelo guia",
            "PAYMENT_APPROVED", "Pagamento aprovado",
            "PAYMENT_REJECTED", "Pagamento recusado",
            "REFUND_EXECUTED", "Reembolso processado",
            "LATE_PAYMENT_REFUNDED", "Pagamento tardio reembolsado",
            "CANCELLED_BY_TOURIST", "Reserva cancelada",
            "CANCELLED_NO_REFUND", "Reserva cancelada sem reembolso",
            "CANCELLED_BY_GUIDE_SLOT", "Horário cancelado pelo guia",
            "HOLD_EXPIRED", "Tempo de pagamento expirado"
    );

    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationLogRepository logRepository;
    private final NotificationSender notificationSender;
    private ProMetrics proMetrics;

    public NotificationService(NotificationPreferenceRepository preferenceRepository,
                               NotificationLogRepository logRepository,
                               NotificationSender notificationSender) {
        this.preferenceRepository = preferenceRepository;
        this.logRepository = logRepository;
        this.notificationSender = notificationSender;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @Transactional(readOnly = true)
    public NotificationPreferenceDTO getPreferences(UUID userId) {
        return preferenceRepository.findById(userId)
                .map(p -> new NotificationPreferenceDTO(
                        p.isEmailBookingConfirmed(),
                        p.isEmailPaymentUpdates(),
                        p.isEmailCancellations(),
                        p.getUpdatedAt()
                ))
                .orElseGet(() -> new NotificationPreferenceDTO(true, true, true, null));
    }

    @Transactional
    public NotificationPreferenceDTO updatePreferences(UUID userId, UpdateNotificationPreferenceDTO dto) {
        NotificationPreference pref = preferenceRepository.findById(userId)
                .orElseGet(() -> {
                    NotificationPreference created = new NotificationPreference();
                    created.setUserId(userId);
                    return created;
                });
        pref.setEmailBookingConfirmed(dto.emailBookingConfirmed());
        pref.setEmailPaymentUpdates(dto.emailPaymentUpdates());
        pref.setEmailCancellations(dto.emailCancellations());
        NotificationPreference saved = preferenceRepository.save(pref);
        return new NotificationPreferenceDTO(
                saved.isEmailBookingConfirmed(),
                saved.isEmailPaymentUpdates(),
                saved.isEmailCancellations(),
                saved.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public Page<NotificationLogResponseDTO> findMine(UUID userId, Pageable pageable) {
        return logRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(NotificationLogResponseDTO::from);
    }

    public static boolean isNotifiableEvent(String eventType) {
        return eventType != null && EVENT_CATEGORIES.containsKey(eventType);
    }

    @Transactional
    public void deliverFromEvent(ReservationEventPayloadV1 payload) {
        if (payload == null) {
            return;
        }
        ReservationDomainEvent event = new ReservationDomainEvent(
                payload.reservationId(),
                payload.touristId(),
                payload.touristEmail(),
                payload.touristName(),
                payload.attractionTitle(),
                payload.eventType(),
                payload.reason()
        );
        if (event.eventType() == null || event.touristId() == null) {
            return;
        }
        Category category = EVENT_CATEGORIES.get(event.eventType());
        if (category == null || event.touristEmail() == null || event.touristEmail().isBlank()) {
            return;
        }

        NotificationPreferenceDTO prefs = getPreferences(event.touristId());
        boolean enabled = switch (category) {
            case BOOKING_CONFIRMED -> prefs.emailBookingConfirmed();
            case PAYMENT_UPDATES -> prefs.emailPaymentUpdates();
            case CANCELLATIONS -> prefs.emailCancellations();
        };

        String subject = buildSubject(event);
        String bodyPreview = buildBodyPreview(event, subject);

        if (!enabled) {
            saveLog(event, subject, bodyPreview, NotificationStatus.SKIPPED_BY_PREFERENCE);
            return;
        }

        NotificationMessage message = new NotificationMessage(
                event.touristEmail(),
                subject,
                bodyPreview,
                event.eventType(),
                event.reservationId()
        );
        NotificationSender.SendResult result;
        try {
            result = notificationSender.send(message);
        } catch (Exception ex) {
            throw new NotificationDeliveryException("Notification sender error: " + ex.getMessage(), ex);
        }
        if (result == null || !result.success()) {
            String err = result != null ? result.errorMessage() : "null send result";
            throw new NotificationDeliveryException("Notification delivery rejected: " + err);
        }

        saveLog(event, subject, bodyPreview, NotificationStatus.SENT);
    }

    private void saveLog(ReservationDomainEvent event,
                         String subject,
                         String bodyPreview,
                         NotificationStatus status) {
        NotificationLog entry = new NotificationLog();
        entry.setUserId(event.touristId());
        entry.setReservationId(event.reservationId());
        entry.setEventType(event.eventType());
        entry.setChannel(NotificationChannel.EMAIL);
        entry.setRecipient(event.touristEmail());
        entry.setSubject(subject);
        entry.setBodyPreview(bodyPreview);
        entry.setStatus(status);
        entry.setProvider(notificationSender.providerName());
        logRepository.save(entry);

        if (proMetrics != null) {
            proMetrics.recordNotification(status.name(), NotificationChannel.EMAIL.name());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleReservationEvent(ReservationDomainEvent event) {
        if (event == null || event.eventType() == null || event.touristId() == null) {
            return;
        }
        Category category = EVENT_CATEGORIES.get(event.eventType());
        if (category == null) {
            return;
        }
        if (event.touristEmail() == null || event.touristEmail().isBlank()) {
            return;
        }

        NotificationPreferenceDTO prefs = getPreferences(event.touristId());
        boolean enabled = switch (category) {
            case BOOKING_CONFIRMED -> prefs.emailBookingConfirmed();
            case PAYMENT_UPDATES -> prefs.emailPaymentUpdates();
            case CANCELLATIONS -> prefs.emailCancellations();
        };

        String subject = buildSubject(event);
        String bodyPreview = buildBodyPreview(event, subject);
        NotificationStatus status;

        if (!enabled) {
            status = NotificationStatus.SKIPPED_BY_PREFERENCE;
        } else {
            NotificationMessage message = new NotificationMessage(
                    event.touristEmail(),
                    subject,
                    bodyPreview,
                    event.eventType(),
                    event.reservationId()
            );
            try {
                NotificationSender.SendResult result = notificationSender.send(message);
                status = (result != null && result.success())
                        ? NotificationStatus.SENT
                        : NotificationStatus.FAILED;
            } catch (Exception ex) {
                log.warn("Notification send failed: eventType={}, reservationId={}, provider={}, error={}",
                        event.eventType(), event.reservationId(), notificationSender.providerName(), ex.getMessage());
                status = NotificationStatus.FAILED;
            }
        }

        NotificationLog entry = new NotificationLog();
        entry.setUserId(event.touristId());
        entry.setReservationId(event.reservationId());
        entry.setEventType(event.eventType());
        entry.setChannel(NotificationChannel.EMAIL);
        entry.setRecipient(event.touristEmail());
        entry.setSubject(subject);
        entry.setBodyPreview(bodyPreview);
        entry.setStatus(status);
        entry.setProvider(notificationSender.providerName());
        logRepository.save(entry);

        if (proMetrics != null) {
            proMetrics.recordNotification(status.name(), NotificationChannel.EMAIL.name());
        }
    }

    private String buildSubject(ReservationDomainEvent event) {
        String base = EVENT_SUBJECTS.getOrDefault(event.eventType(), "Atualização de reserva");
        String title = event.attractionTitle();
        String subject = (title != null && !title.isBlank()) ? base + " — " + title : base;
        return subject.length() > 255 ? subject.substring(0, 255) : subject;
    }

    private String buildBodyPreview(ReservationDomainEvent event, String subject) {
        String name = (event.touristName() != null && !event.touristName().isBlank())
                ? event.touristName()
                : "turista";
        StringBuilder sb = new StringBuilder("Olá, ").append(name).append(". ").append(subject).append(".");
        if (event.reason() != null && !event.reason().isBlank()) {
            sb.append(" Motivo: ").append(event.reason());
        }
        return sb.toString();
    }
}
