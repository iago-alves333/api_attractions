package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.PageDTO;
import br.ufpb.iago.backend.dto.PaymentResponseDTO;
import br.ufpb.iago.backend.dto.ReservationEventResponseDTO;
import br.ufpb.iago.backend.dto.ReservationRequestDTO;
import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.security.CustomUserDetails;
import br.ufpb.iago.backend.service.PaymentService;
import br.ufpb.iago.backend.service.ReservationAuditService;
import br.ufpb.iago.backend.service.ReservationService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reservations")
public class ReservationController {

    private final ReservationService reservationService;
    private final ReservationAuditService reservationAuditService;
    private final PaymentService paymentService;

    public ReservationController(ReservationService reservationService,
                                 ReservationAuditService reservationAuditService,
                                 PaymentService paymentService) {
        this.reservationService = reservationService;
        this.reservationAuditService = reservationAuditService;
        this.paymentService = paymentService;
    }

    /**
     * POST /api/v1/reservations
     * Cria uma nova reserva para o turista autenticado.
     */
    @PostMapping
    public ResponseEntity<ReservationResponseDTO> create(
            @Valid @RequestBody ReservationRequestDTO dto,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        ReservationResponseDTO response = reservationService.create(dto, currentUser.getId(), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * POST /api/v1/reservations/{id}/checkout
     * Cria ou reutiliza a sessão de Checkout Pro para pagamento da reserva pendente.
     */
    @PostMapping("/{id}/checkout")
    public ResponseEntity<PaymentResponseDTO> checkout(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        PaymentResponseDTO response = paymentService.createOrReuseCheckout(id, currentUser.getId(), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * GET /api/v1/reservations/{id}/payments
     * Lista os pagamentos vinculados a uma reserva (turista dono, guia dono ou ADMIN).
     */
    @GetMapping("/{id}/payments")
    public ResponseEntity<List<PaymentResponseDTO>> findPayments(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(
                paymentService.findByReservation(id, currentUser.getId(), currentUser.getRole() == Role.ADMIN)
        );
    }

    /**
     * GET /api/v1/reservations
     * Lista todas as reservas do turista autenticado.
     */
    @GetMapping
    public ResponseEntity<PageDTO<ReservationResponseDTO>> findAll(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PageableDefault(size = 10, sort = "createdAt") Pageable pageable) {

        return ResponseEntity.ok(new PageDTO<>(reservationService.findAllByTourist(currentUser.getId(), pageable)));
    }

    /**
     * GET /api/v1/reservations/{id}
     * Busca uma reserva específica do turista autenticado.
     */
    @GetMapping("/{id}")
    public ResponseEntity<ReservationResponseDTO> findById(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {

        return ResponseEntity.ok(reservationService.findById(id, currentUser.getId()));
    }

    /**
     * PATCH /api/v1/reservations/{id}/cancel
     * Cancela uma reserva do turista autenticado.
     */
    @PatchMapping("/{id}/cancel")
    public ResponseEntity<ReservationResponseDTO> cancel(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {

        ReservationResponseDTO response = reservationService.cancel(id, currentUser.getId());
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{id}/confirm")
    public ResponseEntity<ReservationResponseDTO> confirm(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {

        ReservationResponseDTO response = reservationService.confirm(id, currentUser.getId(), currentUser.getRole() == Role.ADMIN);
        return ResponseEntity.ok(response);
    }

    /**
     * PATCH /api/v1/reservations/{id}/complete
     * Marca uma reserva como concluída. Exige role GUIDE ou ADMIN e ser o dono da atração (ou ADMIN).
     */
    @PatchMapping("/{id}/complete")
    public ResponseEntity<ReservationResponseDTO> complete(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {

        ReservationResponseDTO response = reservationService.complete(id, currentUser.getId(), currentUser.getRole() == Role.ADMIN);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /api/v1/reservations/guide
     * Lista todas as reservas das atrações do guia autenticado.
     */
    @GetMapping("/guide")
    public ResponseEntity<PageDTO<ReservationResponseDTO>> findAllByGuide(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PageableDefault(size = 10, sort = "createdAt") Pageable pageable) {

        return ResponseEntity.ok(new PageDTO<>(reservationService.findAllByGuide(currentUser.getId(), pageable)));
    }

    /**
     * GET /api/v1/reservations/guide/attractions/{attractionId}
     * Lista todas as reservas de uma atração específica do guia autenticado.
     */
    @GetMapping("/guide/attractions/{attractionId}")
    public ResponseEntity<PageDTO<ReservationResponseDTO>> findAllByAttraction(
            @PathVariable UUID attractionId,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PageableDefault(size = 10, sort = "createdAt") Pageable pageable) {

        return ResponseEntity.ok(new PageDTO<>(reservationService.findAllByAttraction(attractionId, currentUser.getId(), currentUser.getRole() == Role.ADMIN, pageable)));
    }

    /**
     * GET /api/v1/reservations/{id}/events
     * Retorna a trilha de auditoria (eventos) de uma reserva para turista dono, guia dono ou ADMIN.
     */
    @GetMapping("/{id}/events")
    public ResponseEntity<List<ReservationEventResponseDTO>> findEvents(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(
                reservationAuditService.findByReservation(id, currentUser.getId(), currentUser.getRole() == Role.ADMIN)
        );
    }
}
