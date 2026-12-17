package com.voidkey.backend.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;

/**
 * Keeps the in-flight Google sign-in request (state, redirect URI) in a short-lived cookie
 * instead of the HTTP session.
 *
 * Why: the default store is the server's memory. When the app runs as several instances
 * that start and stop on demand (serverless hosting), Google's callback can reach an
 * instance that never saw the original request, and sign-in fails with
 * "authorization_request_not_found". A cookie travels with the browser instead.
 *
 * The cookie is HMAC-signed with the JWT secret and the signature is checked before
 * anything is deserialized, so a tampered cookie is ignored rather than trusted.
 */
@Component
public class CookieOAuth2AuthorizationRequestRepository
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    static final String COOKIE_NAME = "voidkey_oauth2_request";
    private static final Duration MAX_AGE = Duration.ofMinutes(5);
    private static final String HMAC = "HmacSHA256";

    private final byte[] signingKey;

    public CookieOAuth2AuthorizationRequestRepository(@Value("${voidkey.jwt.secret}") String secret) {
        this.signingKey = secret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return decode(cookie.getValue());
            }
        }
        return null;
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                         HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) {
            writeCookie(request, response, "", Duration.ZERO);
            return;
        }
        writeCookie(request, response, encode(authorizationRequest), MAX_AGE);
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                 HttpServletResponse response) {
        OAuth2AuthorizationRequest existing = loadAuthorizationRequest(request);
        writeCookie(request, response, "", Duration.ZERO);
        return existing;
    }

    private void writeCookie(HttpServletRequest request, HttpServletResponse response,
                             String value, Duration maxAge) {
        // SameSite=Lax still sends the cookie on Google's top-level redirect back to us.
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, value)
                .path("/")
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
        response.addHeader("Set-Cookie", cookie.toString());
    }

    private String encode(OAuth2AuthorizationRequest authorizationRequest) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(authorizationRequest);
            out.flush();
            String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
            return payload + "." + sign(payload);
        } catch (IOException e) {
            throw new IllegalStateException("Could not store the sign-in request", e);
        }
    }

    private OAuth2AuthorizationRequest decode(String value) {
        int dot = value.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        String payload = value.substring(0, dot);
        byte[] givenSignature = value.substring(dot + 1).getBytes(StandardCharsets.US_ASCII);
        byte[] expectedSignature = sign(payload).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(givenSignature, expectedSignature)) {
            return null; // tampered or signed with another secret: treat as no request
        }
        try (ObjectInputStream in = new ObjectInputStream(
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(payload)))) {
            Object object = in.readObject();
            return object instanceof OAuth2AuthorizationRequest req ? req : null;
        } catch (IOException | ClassNotFoundException | IllegalArgumentException e) {
            return null;
        }
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(signingKey, HMAC));
            byte[] signature = mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
