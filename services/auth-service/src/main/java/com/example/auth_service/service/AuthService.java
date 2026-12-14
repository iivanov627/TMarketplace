package com.example.auth_service.service;

import com.example.auth_service.dto.*;
import com.example.auth_service.entity.PendingRegistration;
import com.example.auth_service.entity.Role;
import com.example.auth_service.entity.User;
import com.example.auth_service.exception.*;
import com.example.auth_service.mail.EmailSender;
import com.example.auth_service.repository.PendingRegistrationRepository;
import com.example.auth_service.repository.RoleRepository;
import com.example.auth_service.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String DEFAULT_ROLE = "BUYER";

    private static final Duration CODE_TTL = Duration.ofMinutes(15);
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    private static final int MAX_ATTEMPTS = 5;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final VerificationCodeService verificationCodeService;
    private final EmailSender emailSender;

    private String dummyHash;

    @PostConstruct
    void init() {
        dummyHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    @Transactional
    public void register(RegisterRequest request) {
        String login = normalize(request.login());
        if (userRepository.existsByLogin(login)) {
            throw new LoginAlreadyTakenException(login);
        }

        String code = verificationCodeService.generate();
        String codeHash = verificationCodeService.hash(code);
        String passwordHash = passwordEncoder.encode(request.password());
        Instant now = Instant.now();
        Instant expiresAt = now.plus(CODE_TTL);

        PendingRegistration pending = pendingRegistrationRepository.findByLogin(login).orElse(null);
        if (pending == null) {
            pending = new PendingRegistration(login, passwordHash, codeHash, expiresAt);
        } else {
            if (pending.getLastSentAt().plus(RESEND_COOLDOWN).isAfter(now)) {
                throw new TooManyRequestsException();
            }
            pending.setPasswordHash(passwordHash);
            pending.setCodeHash(codeHash);
            pending.setExpiresAt(expiresAt);
            pending.setLastSentAt(now);
            pending.resetAttempts();
        }

        pendingRegistrationRepository.save(pending);
        emailSender.sendVerificationCode(login, code);
        log.info("Verification code sent for registration");
    }

    @Transactional(noRollbackFor = InvalidVerificationCodeException.class)
    public UserResponse confirmRegistration(ConfirmRegistrationRequest request) {
        String login = normalize(request.login());
        PendingRegistration pending = pendingRegistrationRepository.findByLogin(login)
                                                                   .orElseThrow(() -> new InvalidVerificationCodeException("Invalid or expired code"));

        if (pending.getExpiresAt().isBefore(Instant.now())) {
            pendingRegistrationRepository.delete(pending);
            throw new InvalidVerificationCodeException("Code has expired, request a new one");
        }

        if (!verificationCodeService.matches(request.code(), pending.getCodeHash())) {
            pending.incrementAttempts();
            if (pending.getAttempts() >= MAX_ATTEMPTS) {
                pendingRegistrationRepository.delete(pending);
                throw new InvalidVerificationCodeException("Too many attempts, register again");
            }
            pendingRegistrationRepository.save(pending);
            throw new InvalidVerificationCodeException("Invalid code");
        }

        Role role = roleRepository.findByName(DEFAULT_ROLE)
                                  .orElseThrow(() -> new IllegalStateException(
                                          "Role " + DEFAULT_ROLE + " not found in database - check migrations"));

        User user = new User(login, pending.getPasswordHash());
        user.addRole(role);

        User saved;
        try {
            saved = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new LoginAlreadyTakenException(login);
        }

        pendingRegistrationRepository.delete(pending);
        log.info("User registered: id={}", saved.getId());
        return toResponse(saved);
    }

    @Transactional
    public void resendCode(ResendCodeRequest request) {
        String login = normalize(request.login());
        PendingRegistration pending = pendingRegistrationRepository.findByLogin(login).orElse(null);
        if (pending == null) {
            return;
        }

        Instant now = Instant.now();
        if (pending.getLastSentAt().plus(RESEND_COOLDOWN).isAfter(now)) {
            throw new TooManyRequestsException();
        }

        String code = verificationCodeService.generate();
        pending.setCodeHash(verificationCodeService.hash(code));
        pending.setExpiresAt(now.plus(CODE_TTL));
        pending.setLastSentAt(now);
        pending.resetAttempts();
        pendingRegistrationRepository.save(pending);

        emailSender.sendVerificationCode(login, code);
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        User user = userRepository.findByLogin(normalize(request.login())).orElse(null);

        boolean hasPassword = user != null && user.getPasswordHash() != null;
        String hashToCheck = hasPassword ? user.getPasswordHash() : dummyHash;
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);

        if (!hasPassword || !passwordMatches) {
            throw new InvalidCredentialsException();
        }

        if (!user.isActive()) {
            throw new AccountDisabledException();
        }
        log.info("User logged in: id={}", user.getId());
        return issueTokens(user);
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public TokenResponse refresh(String rawRefreshToken) {
        UUID userId = refreshTokenService.consume(rawRefreshToken);

        User user = userRepository.findById(userId).filter(User::isActive).orElse(null);
        if (user == null) {
            refreshTokenService.revokeAll(userId);
            throw new InvalidRefreshTokenException();
        }
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revoke(rawRefreshToken);
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .filter(User::isActive)
                .orElseThrow(AccountDisabledException::new);
        return toResponse(user);
    }

    @Scheduled(cron = "0 */30 * * * *")
    @Transactional
    public void deleteExpiredPendingRegistrations() {
        int deleted = pendingRegistrationRepository.deleteExpiredBefore(Instant.now());
        if (deleted > 0) {
            log.info("Expired pending registrations deleted: {}", deleted);
        }
    }

    private TokenResponse issueTokens(User user) {
        String access = jwtService.generateAccessToken(user);
        String refresh = refreshTokenService.create(user.getId());
        return new TokenResponse(access, refresh, "Bearer", jwtService.accessTokenTtlSeconds());
    }

    private UserResponse toResponse(User user) {
        Set<String> roleNames = user.getRoles().stream().map(Role::getName).collect(Collectors.toSet());
        return new UserResponse(user.getId(), user.getLogin(), roleNames);
    }

    private static String normalize(String login) {
        return login.trim().toLowerCase(Locale.ROOT);
    }
}
