package com.voidkey.backend.auth.dto;

import com.voidkey.backend.user.Emails;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank String email,
        @NotBlank String password
) {
    public LoginRequest {
        email = Emails.normalize(email);
    }
}
