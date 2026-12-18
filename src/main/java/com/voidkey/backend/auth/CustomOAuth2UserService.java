package com.voidkey.backend.auth;

import com.voidkey.backend.user.Emails;
import com.voidkey.backend.user.AuthProvider;
import com.voidkey.backend.user.Role;
import com.voidkey.backend.user.User;
import com.voidkey.backend.user.UserRepository;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final UserRepository userRepository;

    public CustomOAuth2UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        // This delegates to Spring's default implementation to actually call Google's
        // userinfo endpoint and validate the token — we're only adding what happens
        // to that data afterward (find-or-create in our own DB), not replacing the
        // OAuth2 protocol handling itself.
        OAuth2User oauth2User = super.loadUser(userRequest);

        String email = Emails.normalize(oauth2User.getAttribute("email"));
        String name = oauth2User.getAttribute("name");

        if (email == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error("no_email", "Your Google account has no email address.", null));
        }
        // Google login signs into any existing account with the same email, so only trust
        // addresses Google itself has verified.
        if (Boolean.FALSE.equals(oauth2User.getAttribute("email_verified"))) {
            throw new OAuth2AuthenticationException(new OAuth2Error("email_not_verified", "Verify your email with Google first, then try again.", null));
        }

        userRepository.findByEmail(email).orElseGet(() -> {
            User newUser = User.builder()
                    .name(name != null ? name : email)
                    .email(email)
                    .authProvider(AuthProvider.GOOGLE)
                    .role(Role.USER)
                    // passwordHash left null — this account can never log in via
                    // email/password, only Google, since User.getPassword() now
                    // returns "" for nulls rather than throwing.
                    .build();
            return userRepository.save(newUser);
        });

        return oauth2User;
    }
}
