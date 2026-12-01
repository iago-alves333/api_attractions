package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.AttractionSlotRequestDTO;
import br.ufpb.iago.backend.dto.AttractionSlotResponseDTO;
import br.ufpb.iago.backend.dto.BatchSlotRequestDTO;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.AttractionSlotService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/attractions/{attractionId}/slots")
public class AttractionSlotController {

    private final AttractionSlotService slotService;

    public AttractionSlotController(AttractionSlotService slotService) {
        this.slotService = slotService;
    }

    @GetMapping
    public ResponseEntity<List<AttractionSlotResponseDTO>> list(
            @PathVariable UUID attractionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return ResponseEntity.ok(slotService.findByAttraction(attractionId, from, to));
    }

    @PostMapping
    public ResponseEntity<AttractionSlotResponseDTO> create(
            @PathVariable UUID attractionId,
            @Valid @RequestBody AttractionSlotRequestDTO dto,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        AttractionSlotResponseDTO response = slotService.create(
                attractionId,
                dto,
                currentUser.getId(),
                currentUser.getRole() == Role.ADMIN
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/batch")
    public ResponseEntity<List<AttractionSlotResponseDTO>> createBatch(
            @PathVariable UUID attractionId,
            @Valid @RequestBody BatchSlotRequestDTO dto,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        List<AttractionSlotResponseDTO> created = slotService.createBatch(
                attractionId,
                dto,
                currentUser.getId(),
                currentUser.getRole() == Role.ADMIN
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/{slotId}/cancel")
    public ResponseEntity<AttractionSlotResponseDTO> cancel(
            @PathVariable UUID attractionId,
            @PathVariable UUID slotId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        AttractionSlotResponseDTO response = slotService.cancel(
                attractionId,
                slotId,
                currentUser.getId(),
                currentUser.getRole() == Role.ADMIN
        );
        return ResponseEntity.ok(response);
    }
}
