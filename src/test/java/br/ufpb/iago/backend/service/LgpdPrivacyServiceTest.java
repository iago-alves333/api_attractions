package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.NotificationPreferenceDTO;
import br.ufpb.iago.backend.dto.UserDataExportDTO;
import br.ufpb.iago.backend.dto.UserResponseDTO;
import br.ufpb.iago.backend.mapper.ReservationMapper;
import br.ufpb.iago.backend.mapper.ReviewMapper;
import br.ufpb.iago.backend.mapper.UserMapper;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.RefreshTokenRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.ReviewRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LgpdPrivacyServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private UserMapper userMapper;
    @Mock private ReservationRepository reservationRepository;
    @Mock private ReservationMapper reservationMapper;
    @Mock private ReviewRepository reviewRepository;
    @Mock private ReviewMapper reviewMapper;
    @Mock private NotificationService notificationService;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private LgpdPrivacyService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new LgpdPrivacyService(
                userRepository, userMapper, reservationRepository, reservationMapper,
                reviewRepository, reviewMapper, notificationService, refreshTokenRepository, passwordEncoder
        );
        user = new User();
        user.setId(UUID.randomUUID());
        user.setName("Maria Turista");
        user.setEmail("maria@titureco.com");
        user.setPassword("hashed");
        user.setRole(Role.TOURIST);
        user.setTermsVersion("1.0");
        user.setTermsAcceptedAt(LocalDateTime.now().minusDays(10));
    }

    @Test
    @DisplayName("Deve exportar pacote JSON com perfil, preferências, reservas, avaliações e notificações")
    void exportUserDataReturnsStructuredPayload() {
        UUID userId = user.getId();
        UserResponseDTO profile = new UserResponseDTO(
                userId, user.getName(), user.getEmail(), Role.TOURIST, null, "1.0", user.getTermsAcceptedAt());
        NotificationPreferenceDTO prefs = new NotificationPreferenceDTO(true, true, false, null);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userMapper.toResponseDTO(user)).thenReturn(profile);
        when(reservationRepository.findAllByTouristId(eq(userId), any(Pageable.class))).thenReturn(Page.empty());
        when(reviewRepository.findAllByTouristId(eq(userId), any(Pageable.class))).thenReturn(Page.empty());
        when(notificationService.findMine(eq(userId), any(Pageable.class))).thenReturn(Page.empty());
        when(notificationService.getPreferences(userId)).thenReturn(prefs);

        UserDataExportDTO export = service.exportUserData(userId);

        assertThat(export.exportedAt()).isNotNull();
        assertThat(export.profile().email()).isEqualTo("maria@titureco.com");
        assertThat(export.profile().termsVersion()).isEqualTo("1.0");
        assertThat(export.notificationPreferences()).isEqualTo(prefs);
        assertThat(export.reservations()).isEmpty();
        assertThat(export.reviews()).isEmpty();
        assertThat(export.notifications()).isEmpty();
    }

    @Test
    @DisplayName("Deve anonimizar nome, e-mail, senha e revogar refresh tokens preservando histórico")
    void anonymizeAccountMasksPiiAndRevokesTokens() {
        UUID userId = user.getId();
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode(anyString())).thenReturn("random-new-hash");

        service.anonymizeAccount(userId);

        assertThat(user.getName()).isEqualTo("Usuário anonimizado");
        assertThat(user.getEmail()).isEqualTo("anon-" + userId + "@anonymized.local");
        assertThat(user.getPassword()).isEqualTo("random-new-hash");
        assertThat(user.getAnonymizedAt()).isNotNull();
        verify(userRepository).save(user);
        verify(refreshTokenRepository).deleteAllByUser(user);
    }
}
