package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.UserDataExportDTO;
import br.ufpb.iago.backend.exception.UserNotFoundException;
import br.ufpb.iago.backend.mapper.ReservationMapper;
import br.ufpb.iago.backend.mapper.ReviewMapper;
import br.ufpb.iago.backend.mapper.UserMapper;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.RefreshTokenRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.ReviewRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class LgpdPrivacyService {

    private static final int EXPORT_LIMIT = 500;

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final ReservationRepository reservationRepository;
    private final ReservationMapper reservationMapper;
    private final ReviewRepository reviewRepository;
    private final ReviewMapper reviewMapper;
    private final NotificationService notificationService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;

    public LgpdPrivacyService(UserRepository userRepository,
                              UserMapper userMapper,
                              ReservationRepository reservationRepository,
                              ReservationMapper reservationMapper,
                              ReviewRepository reviewRepository,
                              ReviewMapper reviewMapper,
                              NotificationService notificationService,
                              RefreshTokenRepository refreshTokenRepository,
                              PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.reservationRepository = reservationRepository;
        this.reservationMapper = reservationMapper;
        this.reviewRepository = reviewRepository;
        this.reviewMapper = reviewMapper;
        this.notificationService = notificationService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public UserDataExportDTO exportUserData(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(UserNotFoundException::new);
        var pageable = PageRequest.of(0, EXPORT_LIMIT);

        var reservations = reservationRepository.findAllByTouristId(userId, pageable)
                .getContent().stream()
                .map(reservationMapper::toResponseDTO)
                .toList();
        var reviews = reviewRepository.findAllByTouristId(userId, pageable)
                .getContent().stream()
                .map(reviewMapper::toResponseDTO)
                .toList();
        var notifications = notificationService.findMine(userId, pageable).getContent();
        var prefs = notificationService.getPreferences(userId);

        return new UserDataExportDTO(
                LocalDateTime.now(),
                userMapper.toResponseDTO(user),
                prefs,
                reservations,
                reviews,
                notifications
        );
    }

    @Transactional
    public void anonymizeAccount(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(UserNotFoundException::new);

        if (user.getAnonymizedAt() != null) {
            return;
        }

        user.setName("Usuário anonimizado");
        user.setEmail("anon-" + user.getId() + "@anonymized.local");
        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setAnonymizedAt(LocalDateTime.now());
        userRepository.save(user);
        refreshTokenRepository.deleteAllByUser(user);
    }
}
