package com.voidkey.backend.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.voidkey.backend.auth.JwtService;
import com.voidkey.backend.user.User;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Email + password sign-up and login. */
class AuthIntegrationTest extends MockedSearchIntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwtService;

    String tokenFor(String email) {
        return jwtService.generateToken(User.builder().email(email).name("x").build());
    }

    void insertUser(String email) {
        jdbc.update("INSERT INTO users (name, email, password_hash, auth_provider, role, created_at) "
                + "VALUES (?, ?, 'x', 'LOCAL', 'USER', now())", "Old " + email, email);
    }

    static final String PASSWORD = "integration-pass";

    String uniqueTag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    ApiClient.Response signup(String email, String password) {
        return api.post("/api/auth/signup", null, Map.of("name", "Auth Test", "email", email, "password", password));
    }

    ApiClient.Response login(String email, String password) {
        return api.post("/api/auth/login", null, Map.of("email", email, "password", password));
    }

    @Test
    @DisplayName("Emails are stored lowercased and match at login whatever the capitals or spaces")
    void emailCaseAndSpacesDontMatter() {
        String tag = uniqueTag();
        var r = signup("  Asha." + tag + "@Example.TEST ", PASSWORD);
        ApiClient.expect(201, r);
        assertThat(r.body().get("email").asText()).isEqualTo("asha." + tag + "@example.test");

        ApiClient.expect(200, login("asha." + tag + "@example.test", PASSWORD));
        ApiClient.expect(200, login("ASHA." + tag + "@EXAMPLE.test", PASSWORD));
        ApiClient.expect(200, login(" Asha." + tag + "@example.test  ", PASSWORD));
    }

    @Test
    @DisplayName("The same address with different capitals can't make a second account")
    void noDuplicateByCase() {
        String tag = uniqueTag();
        ApiClient.expect(201, signup("dup-" + tag + "@example.test", PASSWORD));
        var again = signup("DUP-" + tag + "@Example.Test", PASSWORD);
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body().get("error").asText()).contains("already exists");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE lower(email) = ?", Long.class,
                "dup-" + tag + "@example.test")).isEqualTo(1);
    }

    @Test
    @DisplayName("A token issued before an email was lowercased still signs in to that account")
    void oldTokenAfterLowercasing() {
        String lower = "old-" + uniqueTag() + "@example.test";
        insertUser(lower);
        var me = api.get("/api/me", tokenFor(lower.toUpperCase()));
        ApiClient.expect(200, me);
        assertThat(me.body().get("email").asText()).isEqualTo(lower);
    }

    @Test
    @DisplayName("Two old accounts differing only by capitals: each token resolves to its own account")
    void clashingOldAccountsStayApart() {
        String lower = "clash-" + uniqueTag() + "@example.test";
        String mixed = "Clash" + lower.substring(5);
        insertUser(lower);
        insertUser(mixed);

        var me = api.get("/api/me", tokenFor(mixed));
        ApiClient.expect(200, me);
        assertThat(me.body().get("email").asText()).isEqualTo(mixed);
        assertThat(api.get("/api/me", tokenFor(lower)).body().get("email").asText()).isEqualTo(lower);
    }

    @Test
    @DisplayName("Passwords are capped at 72 bytes, the part BCrypt reads; 72 is fine, 73 is a 400")
    void passwordByteCap() {
        String tag = uniqueTag();
        ApiClient.expect(201, signup("cap72-" + tag + "@example.test", "a".repeat(72)));

        var tooLong = signup("cap73-" + tag + "@example.test", "a".repeat(73));
        assertThat(tooLong.status()).isEqualTo(400);
        assertThat(tooLong.body().get("password").asText()).contains("72");

        // 40 "é" are only 40 characters but 80 bytes.
        assertThat(signup("accent-" + tag + "@example.test", "é".repeat(40)).status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email LIKE ?", Long.class,
                "cap73-" + tag + "%")).isZero();
    }

    @Test
    @DisplayName("A Google-only account gets a 'use Google' hint on password login and on sign-up")
    void googleOnlyAccountHint() {
        String email = "google-" + uniqueTag() + "@example.test";
        jdbc.update("INSERT INTO users (name, email, auth_provider, role, created_at) VALUES (?, ?, 'GOOGLE', 'USER', now())",
                "Google User", email);

        var r = login(email, PASSWORD);
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.body().get("error").asText()).contains("Google");

        var s = signup(email.toUpperCase(), PASSWORD);
        assertThat(s.status()).isEqualTo(409);
        assertThat(s.body().get("error").asText()).contains("Google");
    }

    @Test
    @DisplayName("Wrong password and unknown email get the same reply")
    void wrongPasswordAndUnknownEmailLookAlike() {
        String email = "real-" + uniqueTag() + "@example.test";
        ApiClient.expect(201, signup(email, PASSWORD));
        var wrong = login(email, PASSWORD + "x");
        var unknown = login("nobody-" + uniqueTag() + "@example.test", PASSWORD);
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(wrong.body()).isEqualTo(unknown.body());
    }
}
