package com.voidkey.backend.user;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Why User implements UserDetails directly (instead of a separate adapter class):
 * it's fewer moving parts for a project this size, and Spring Security only cares
 * about the UserDetails contract — it never touches your entity's other fields.
 * If this project grows and User accumulates a lot of unrelated fields, splitting
 * out a dedicated UserPrincipal class becomes worth it. Know that trade-off exists;
 * don't feel obligated to do it prematurely.
 */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true)
    private String email;

    // Nullable now — a GOOGLE-provider user never has a local password at all.
    @Column(name = "password_hash")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_provider", nullable = false)
    @Builder.Default
    private AuthProvider authProvider = AuthProvider.LOCAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (authProvider == null) authProvider = AuthProvider.LOCAL;
    }

    // ---- UserDetails contract ----
    // These four methods are what Spring Security's filter chain actually calls.
    // Everything above is your own domain data; everything below is the "adapter"
    // that lets Spring Security understand your User as something it can authenticate.

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        // Returning null here (rather than "") can NPE deep inside Spring Security's
        // password comparison internals for GOOGLE accounts, which never authenticate
        // via this path anyway but still get loaded as a UserDetails elsewhere.
        return passwordHash != null ? passwordHash : "";
    }

    @Override
    public String getUsername() {
        return email; // we authenticate by email, not a separate username field
    }

    @Override
    public boolean isAccountNonExpired() { return true; }

    @Override
    public boolean isAccountNonLocked() { return true; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled() { return true; }
}
