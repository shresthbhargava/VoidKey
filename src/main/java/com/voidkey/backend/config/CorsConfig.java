package com.voidkey.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Why this exists separately from SecurityConfig: your frontend (built in Antigravity)
 * will run on a different origin (different port locally, different domain in prod)
 * than this API. Without CORS rules, the browser blocks the frontend's fetch() calls
 * before they even reach Spring — this is a browser-enforced restriction, not
 * something Postman/curl will ever show you, which is why "it works in Postman but
 * not the browser" is almost always a missing-CORS-config problem.
 *
 * Allowed origins come from voidkey.cors.allowed-origins (comma-separated; env
 * CORS_ALLOWED_ORIGINS), e.g. "https://voidkey.vercel.app" when hosted. Never use "*"
 * together with allowCredentials(true): browsers reject that combination anyway, and it
 * would defeat the purpose of CORS.
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${voidkey.cors.allowed-origins}") String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
