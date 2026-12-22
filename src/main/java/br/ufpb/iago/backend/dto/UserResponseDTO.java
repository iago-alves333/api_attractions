package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.Role;

import java.time.LocalDateTime;
import java.util.UUID;

public record UserResponseDTO(
        UUID id,
        String name,
        String email,
        Role role,
        LocalDateTime createdAt,
        String termsVersion,
        LocalDateTime termsAcceptedAt
) implements java.io.Serializable {
    public UserResponseDTO(UUID id, String name, String email, Role role, LocalDateTime createdAt) {
        this(id, name, email, role, createdAt, null, null);
    }
}
