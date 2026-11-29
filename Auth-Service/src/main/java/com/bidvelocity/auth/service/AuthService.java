package com.bidvelocity.auth.service;

import com.bidvelocity.auth.dto.LoginRequest;
import com.bidvelocity.auth.dto.LoginResponse;
import com.bidvelocity.auth.dto.RegisterRequest;
import com.bidvelocity.auth.dto.RegisterResponse;
import com.bidvelocity.auth.dto.UserProfileResponse;
import com.bidvelocity.auth.entity.Role;
import com.bidvelocity.auth.entity.User;
import com.bidvelocity.auth.exception.InvalidCredentialsException;
import com.bidvelocity.auth.exception.UserAlreadyExistsException;
import com.bidvelocity.auth.repository.UserRepository;
import com.bidvelocity.auth.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();
        String email = request.getEmail().trim().toLowerCase();

        log.info("Processing registration attempt for username='{}'", username);

        Role assignedRole = resolveRegistrationRole(request.getRole());

        if (userRepository.existsByUsername(username)) {
            log.warn("Registration rejected: username='{}' already exists", username);
            throw new UserAlreadyExistsException("Username already exists");
        }

        if (userRepository.existsByEmail(email)) {
            log.warn("Registration rejected: email='{}' already exists", email);
            throw new UserAlreadyExistsException("Email already exists");
        }

        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(assignedRole);

        User savedUser = userRepository.save(user);
        log.info("User registered successfully with userId={}, role={}", savedUser.getId(), savedUser.getRole());
        return new RegisterResponse(
                "User registered successfully",
                savedUser.getId(),
                savedUser.getUsername(),
                savedUser.getEmail(),
                savedUser.getRole().name()
        );
    }

    private Role resolveRegistrationRole(String requestedRole) {
        if (requestedRole == null || requestedRole.trim().isEmpty()) {
            return Role.BIDDER;
        }
        String normalized = requestedRole.trim().toUpperCase();
        if ("ADMIN".equals(normalized)) {
            log.warn("Rejected attempt to self-register as ADMIN");
            throw new SecurityException("Self-registration as ADMIN is forbidden");
        }
        if ("SELLER".equals(normalized)) {
            return Role.SELLER;
        }
        if ("BIDDER".equals(normalized)) {
            return Role.BIDDER;
        }
        throw new IllegalArgumentException("Invalid role requested. Allowed roles: BIDDER, SELLER");
    }

    @Transactional(readOnly = true)
    public List<UserProfileResponse> getAllUsersForAdmin() {
        return userRepository.findAll().stream()
                .map(UserProfileResponse::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String username = request.getUsername().trim();
        log.info("Processing login attempt for username='{}'", username);

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> {
                    log.warn("Login failed: username='{}' not found", username);
                    return new InvalidCredentialsException("Invalid username or password");
                });

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            log.warn("Login failed: password mismatch for username='{}'", username);
            throw new InvalidCredentialsException("Invalid username or password");
        }

        String token = jwtService.generateToken(
                user.getId(),
                user.getUsername(),
                user.getRole().name()
        );

        log.info("Login successful for userId={}, username='{}', role={}", user.getId(), user.getUsername(), user.getRole());

        return new LoginResponse(
                token,
                user.getUsername(),
                user.getRole().name(),
                user.getId()
        );
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getUserProfile(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new InvalidCredentialsException("User not found"));

        return UserProfileResponse.fromEntity(user);
    }
}
