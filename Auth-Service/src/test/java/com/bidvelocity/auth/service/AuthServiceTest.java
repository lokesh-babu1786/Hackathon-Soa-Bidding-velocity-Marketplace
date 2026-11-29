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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    private User sampleUser;

    @BeforeEach
    void setUp() {
        sampleUser = new User();
        sampleUser.setId(101L);
        sampleUser.setUsername("testbidder");
        sampleUser.setEmail("bidder@example.com");
        sampleUser.setPassword("encodedPassword123");
        sampleUser.setRole(Role.BIDDER);
    }

    @Test
    @DisplayName("Registration succeeds and assigns default BIDDER role")
    void testRegisterSuccess() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("newuser");
        request.setEmail("newuser@example.com");
        request.setPassword("Secret123");

        when(userRepository.existsByUsername("newuser")).thenReturn(false);
        when(userRepository.existsByEmail("newuser@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Secret123")).thenReturn("encodedSecret123");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(102L);
            return u;
        });

        RegisterResponse result = authService.register(request);

        assertNotNull(result);
        assertEquals("User registered successfully", result.getMessage());
        assertEquals(102L, result.getUserId());
        assertEquals("newuser", result.getUsername());
        assertEquals("newuser@example.com", result.getEmail());
        assertEquals("BIDDER", result.getRole());
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    @DisplayName("Registration rejects public ADMIN role elevation")
    void testRegisterAdminForbidden() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("eviladmin");
        request.setEmail("evil@example.com");
        request.setPassword("Secret123");
        request.setRole("ADMIN");

        assertThrows(SecurityException.class, () -> authService.register(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Registration rejects duplicate username")
    void testRegisterDuplicateUsername() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("testbidder");
        request.setEmail("unique@example.com");
        request.setPassword("Secret123");

        when(userRepository.existsByUsername("testbidder")).thenReturn(true);

        assertThrows(UserAlreadyExistsException.class, () -> authService.register(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Registration rejects duplicate email")
    void testRegisterDuplicateEmail() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("uniqueuser");
        request.setEmail("bidder@example.com");
        request.setPassword("Secret123");

        when(userRepository.existsByUsername("uniqueuser")).thenReturn(false);
        when(userRepository.existsByEmail("bidder@example.com")).thenReturn(true);

        assertThrows(UserAlreadyExistsException.class, () -> authService.register(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Login succeeds and returns valid userId, token, username, role")
    void testLoginSuccess() {
        LoginRequest request = new LoginRequest();
        request.setUsername("testbidder");
        request.setPassword("Password123");

        when(userRepository.findByUsername("testbidder")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches("Password123", "encodedPassword123")).thenReturn(true);
        when(jwtService.generateToken(101L, "testbidder", "BIDDER")).thenReturn("mock.jwt.token");

        LoginResponse response = authService.login(request);

        assertNotNull(response);
        assertEquals(101L, response.getUserId());
        assertEquals("testbidder", response.getUsername());
        assertEquals("BIDDER", response.getRole());
        assertEquals("mock.jwt.token", response.getToken());
    }

    @Test
    @DisplayName("Login rejects non-existent username")
    void testLoginUserNotFound() {
        LoginRequest request = new LoginRequest();
        request.setUsername("unknownuser");
        request.setPassword("Password123");

        when(userRepository.findByUsername("unknownuser")).thenReturn(Optional.empty());

        assertThrows(InvalidCredentialsException.class, () -> authService.login(request));
    }

    @Test
    @DisplayName("Login rejects incorrect password")
    void testLoginWrongPassword() {
        LoginRequest request = new LoginRequest();
        request.setUsername("testbidder");
        request.setPassword("WrongPassword");

        when(userRepository.findByUsername("testbidder")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches("WrongPassword", "encodedPassword123")).thenReturn(false);

        assertThrows(InvalidCredentialsException.class, () -> authService.login(request));
    }

    @Test
    @DisplayName("Get user profile returns verified userId, username, email, and role")
    void testGetUserProfile() {
        when(userRepository.findByUsername("testbidder")).thenReturn(Optional.of(sampleUser));

        UserProfileResponse profile = authService.getUserProfile("testbidder");

        assertEquals(101L, profile.getUserId());
        assertEquals("testbidder", profile.getUsername());
        assertEquals("bidder@example.com", profile.getEmail());
        assertEquals("BIDDER", profile.getRole());
    }

    @Test
    @DisplayName("Admin user summary returns UserProfileResponse DTOs without password hashes")
    void testGetAllUsersForAdminOmitsPasswords() {
        when(userRepository.findAll()).thenReturn(List.of(sampleUser));

        List<UserProfileResponse> users = authService.getAllUsersForAdmin();

        assertEquals(1, users.size());
        assertEquals("testbidder", users.get(0).getUsername());
        assertEquals("BIDDER", users.get(0).getRole());
        assertEquals("bidder@example.com", users.get(0).getEmail());
    }
}
