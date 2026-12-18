package br.ufpb.iago.backend.notification;

public interface NotificationSender {

    record SendResult(boolean success, String errorMessage) {
    }

    SendResult send(NotificationMessage message);

    String providerName();
}
