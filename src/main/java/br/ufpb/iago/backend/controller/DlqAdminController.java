package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.DlqMessageResponseDTO;
import br.ufpb.iago.backend.dto.PageDTO;
import br.ufpb.iago.backend.model.DlqStatus;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.DlqService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/dlq")
public class DlqAdminController {

    private final DlqService dlqService;

    public DlqAdminController(DlqService dlqService) {
        this.dlqService = dlqService;
    }

    @GetMapping
    public ResponseEntity<PageDTO<DlqMessageResponseDTO>> list(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails currentUser,
            @RequestParam(required = false) DlqStatus status,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(new PageDTO<>(dlqService.list(status, pageable)));
    }

    @PostMapping("/{id}/reprocess")
    public ResponseEntity<DlqMessageResponseDTO> reprocess(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails currentUser,
            @PathVariable UUID id) {
        return ResponseEntity.ok(dlqService.reprocess(id));
    }
}
