package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.GuideSummaryResponseDTO;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.GuideAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/guide/analytics")
@Tag(name = "Guide Analytics", description = "Resumo financeiro e de ocupação para o painel do guia")
public class GuideAnalyticsController {

    private final GuideAnalyticsService analyticsService;

    public GuideAnalyticsController(GuideAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/summary")
    @Operation(summary = "Resumo financeiro e operacional do guia autenticado")
    public ResponseEntity<GuideSummaryResponseDTO> summary(
            @AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails currentUser,
            @RequestParam(required = false) UUID guideId) {
        UUID targetGuideId = (currentUser.getRole() == Role.ADMIN && guideId != null)
                ? guideId
                : currentUser.getId();
        return ResponseEntity.ok(analyticsService.getSummary(targetGuideId));
    }
}
