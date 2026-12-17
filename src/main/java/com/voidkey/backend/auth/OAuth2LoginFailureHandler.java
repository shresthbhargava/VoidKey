package com.voidkey.backend.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Sends a failed Google sign-in (cancelled consent, bad client settings, unverified email)
 * back to the React app with a readable reason, instead of Spring's default /login page.
 */
@Component
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    private final String frontendUrl;

    public OAuth2LoginFailureHandler(@Value("${voidkey.frontend-url}") String frontendUrl) {
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String message = "Google sign-in did not complete. Please try again.";
        if (exception instanceof OAuth2AuthenticationException oauthEx) {
            String code = oauthEx.getError().getErrorCode();
            String description = oauthEx.getError().getDescription();
            if ("access_denied".equals(code)) {
                message = "Google sign-in was cancelled.";
            } else if ("authorization_request_not_found".equals(code)) {
                message = "The sign-in took too long or was started in another tab. Please try again.";
            } else if ("invalid_client".equals(code) || "invalid_token_response".equals(code)) {
                message = "Google rejected this app's keys. Check GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET in the backend .env file.";
            } else if (description != null && !description.isBlank()) {
                message = description;
            } else if (code != null && !code.isBlank()) {
                message = "Google sign-in failed (" + code + ").";
            }
        }
        response.sendRedirect(frontendUrl + "/oauth-callback#error="
                + URLEncoder.encode(message, StandardCharsets.UTF_8));
    }
}
