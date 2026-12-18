package br.ufpb.iago.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "user_notification_preferences")
public class NotificationPreference {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "email_booking_confirmed", nullable = false)
    private boolean emailBookingConfirmed = true;

    @Column(name = "email_payment_updates", nullable = false)
    private boolean emailPaymentUpdates = true;

    @Column(name = "email_cancellations", nullable = false)
    private boolean emailCancellations = true;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public boolean isEmailBookingConfirmed() {
        return emailBookingConfirmed;
    }

    public void setEmailBookingConfirmed(boolean emailBookingConfirmed) {
        this.emailBookingConfirmed = emailBookingConfirmed;
    }

    public boolean isEmailPaymentUpdates() {
        return emailPaymentUpdates;
    }

    public void setEmailPaymentUpdates(boolean emailPaymentUpdates) {
        this.emailPaymentUpdates = emailPaymentUpdates;
    }

    public boolean isEmailCancellations() {
        return emailCancellations;
    }

    public void setEmailCancellations(boolean emailCancellations) {
        this.emailCancellations = emailCancellations;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
