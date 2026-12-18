package com.voidkey.backend.auth;

import com.voidkey.backend.auth.dto.AuthResponse;
import com.voidkey.backend.auth.dto.LoginRequest;
import com.voidkey.backend.auth.dto.SignupRequest;
import com.voidkey.backend.user.Role;
import com.voidkey.backend.user.User;
import com.voidkey.backend.user.UserRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

/**
 * Two endpoints only. Notice signup does NOT go through AuthenticationManager (there's
 * no existing credential to check yet) while login DOES — that asymmetry is the whole
 * point of AuthenticationManager: it's the thing that actually verifies a raw password
 * against the stored hash, via the AuthenticationProvider/PasswordEncoder wired in
 * SecurityConfig.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    static final String EXISTS = "An account with this email already exists. Log in instead.";
    static final String EXISTS_GOOGLE =
            "An account with this email already exists and uses Google sign-in. Click \"Continue with Google\".";
    static final String USE_GOOGLE =
            "This account uses Google sign-in, so it has no password. Click \"Continue with Google\".";
    static final String PASSWORD_TOO_LONG =
            "Password can be at most " + SignupRequest.MAX_PASSWORD_BYTES + " characters.";

    /** Accounts made through Google have no password to check. */
    private static boolean googleOnly(Optional<User> user) {
        return user.isPresent() && user.get().getPasswordHash() == null;
    }

    private ResponseEntity<Map<String, String>> alreadyExists(String email) {
        String message = googleOnly(userRepository.findByEmail(email)) ? EXISTS_GOOGLE : EXISTS;
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
    }

    @PostMapping("/signup")
    public ResponseEntity<?> signup(@Valid @RequestBody SignupRequest request) {
        // BCrypt silently ignores everything past 72 bytes, so a longer password would be
        // accepted but only partly checked. Measured in bytes: accented letters take 2+.
        if (request.password().getBytes(StandardCharsets.UTF_8).length > SignupRequest.MAX_PASSWORD_BYTES) {
            return ResponseEntity.badRequest().body(Map.of("password", PASSWORD_TOO_LONG));
        }
        if (userRepository.existsByEmail(request.email())) {
            // 409 Conflict, not 400 — the request was well-formed, it's the STATE
            // (email already taken) that's the problem. This distinction is a small
            // but real signal of API design maturity.
            return alreadyExists(request.email());
        }

        User user = User.builder()
                .name(request.name())
                .email(request.email())
                .passwordHash(passwordEncoder.encode(request.password()))
                .role(Role.USER)
                .build();

        // existsByEmail above is only a fast path for the common case. Two concurrent
        // signups can both pass it; the users.email UNIQUE constraint is what actually
        // decides, so the loser's insert fails here and gets the same 409.
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            return alreadyExists(request.email());
        }

        String token = jwtService.generateToken(user);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AuthResponse(token, user.getName(), user.getEmail()));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        // A Google account has no password, so no password can be right: say what to do
        // instead of a bare "invalid". (Sign-up already reveals that an email is taken,
        // so this tells nobody anything new.)
        if (googleOnly(userRepository.findByEmail(request.email()))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", USE_GOOGLE));
        }
        // This line does the real work: it loads the user, checks the password against
        // the BCrypt hash, and throws BadCredentialsException if it doesn't match.
        // We don't write any password-comparison code ourselves — never do, for auth.
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.email(), request.password())
        );

        User user = userRepository.findByEmail(request.email())
                .orElseThrow(); // safe: authenticate() above already proved this user exists

        String token = jwtService.generateToken(user);
        return ResponseEntity.ok(new AuthResponse(token, user.getName(), user.getEmail()));
    }
}
