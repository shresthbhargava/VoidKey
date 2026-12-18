package com.voidkey.backend.user;

import java.util.Locale;

/**
 * One spelling per email address. Addresses are matched case-insensitively in practice
 * (Google always reports them in lowercase), so they are trimmed and lowercased before
 * they are stored or looked up. Without this, "Asha@X.com" and "asha@x.com" would be two
 * accounts, and Google sign-in would not find an account created with capitals.
 */
public final class Emails {

    private Emails() {}

    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
