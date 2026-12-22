package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.UserDataExportDTO;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.LgpdPrivacyService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me")
public class PrivacyController {

    private final LgpdPrivacyService lgpdPrivacyService;

    public PrivacyController(LgpdPrivacyService lgpdPrivacyService) {
        this.lgpdPrivacyService = lgpdPrivacyService;
    }

    @GetMapping("/data-export")
    public ResponseEntity<UserDataExportDTO> exportMyData(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails userDetails) {
        UserDataExportDTO export = lgpdPrivacyService.exportUserData(userDetails.getId());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"titureco-dados-pessoais.json\"")
                .body(export);
    }

    @PostMapping("/anonymize")
    public ResponseEntity<Void> anonymizeMyAccount(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails userDetails) {
        lgpdPrivacyService.anonymizeAccount(userDetails.getId());
        return ResponseEntity.noContent().build();
    }
}
