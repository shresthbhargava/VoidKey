package com.voidkey.backend.config;

import com.voidkey.backend.user.Emails;
import com.voidkey.backend.user.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@Configuration
public class UserDetailsServiceConfig {

    @Bean
    public UserDetailsService userDetailsService(UserRepository userRepository) {
        // Exact match first: if two old accounts differ only by capitals (V9 leaves those
        // alone), a token must still resolve to the account it was issued for. Then the
        // normalized form, so tokens issued before V9 lowercased an email keep working.
        return email -> userRepository.findByEmail(email)
                .or(() -> userRepository.findByEmail(Emails.normalize(email)))
                .orElseThrow(() -> new UsernameNotFoundException("No user with email: " + email));
    }
}