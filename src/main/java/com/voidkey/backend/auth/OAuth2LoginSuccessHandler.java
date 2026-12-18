package com.voidkey.backend.auth;

import com.voidkey.backend.user.Emails;
import com.voidkey.backend.user.User;
import com.voidkey.backend.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class OAuth2LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final String frontendUrl;

    public OAuth2LoginSuccessHandler(UserRepository userRepository,
                                     JwtService jwtService,
                                     @Value("${voidkey.frontend-url}") String frontendUrl) {
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2User oauth2User = (OAuth2User) authentication.getPrincipal();
        String email = Emails.normalize(oauth2User.getAttribute("email"));

        // CustomOAuth2UserService already guaranteed this row exists — if it's
        // somehow missing here, that's a real bug worth failing loudly on rather
        // than silently redirecting an unauthenticated user back to the frontend.
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException(
                        "OAuth login succeeded but no User row exists for " + email));

        String token = jwtService.generateToken(user);

        // Token goes in the URL fragment (#), not a query param (?) — fragments are
        // never sent to the server in subsequent requests or logged by proxies/servers,
        // which matters since this token is equivalent to a password.
        String redirectUrl = frontendUrl + "/oauth-callback#token=" + token
                + "&name=" + java.net.URLEncoder.encode(user.getName(), java.nio.charset.StandardCharsets.UTF_8)
                + "&email=" + java.net.URLEncoder.encode(user.getEmail(), java.nio.charset.StandardCharsets.UTF_8);

        getRedirectStrategy().sendRedirect(request, response, redirectUrl);
    }
}
