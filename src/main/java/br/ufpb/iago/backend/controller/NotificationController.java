package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.NotificationLogResponseDTO;
import br.ufpb.iago.backend.dto.NotificationPreferenceDTO;
import br.ufpb.iago.backend.dto.PageDTO;
import br.ufpb.iago.backend.dto.UpdateNotificationPreferenceDTO;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.NotificationService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/users/me/notification-preferences")
    public ResponseEntity<NotificationPreferenceDTO> getPreferences(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails userDetails) {
        return ResponseEntity.ok(notificationService.getPreferences(userDetails.getId()));
    }

    @PutMapping("/users/me/notification-preferences")
    public ResponseEntity<NotificationPreferenceDTO> updatePreferences(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails userDetails,
            @RequestBody UpdateNotificationPreferenceDTO dto) {
        return ResponseEntity.ok(notificationService.updatePreferences(userDetails.getId(), dto));
    }

    @GetMapping("/notifications/mine")
    public ResponseEntity<PageDTO<NotificationLogResponseDTO>> findMine(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails userDetails,
            @PageableDefault(size = 10) Pageable pageable) {
        return ResponseEntity.ok(new PageDTO<>(notificationService.findMine(userDetails.getId(), pageable)));
    }
}
