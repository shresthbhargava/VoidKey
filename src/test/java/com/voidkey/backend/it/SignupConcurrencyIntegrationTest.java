package com.voidkey.backend.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Finding #5: check-then-insert signup race. */
class SignupConcurrencyIntegrationTest extends MockedSearchIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("#5 Concurrent signups with one email: exactly one 201, the rest 409, never a 500")
    void concurrentSignupSameEmail() throws Exception {
        String email = "race-" + UUID.randomUUID() + "@example.test";
        int attempts = 10;

        List<Integer> statuses = AgentIntegrationTest.runConcurrently(attempts, i ->
                api.post("/api/auth/signup", null,
                        Map.of("name", "Racer " + i, "email", email, "password", "integration-pass")).status());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(attempts - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, email)).isEqualTo(1);
    }

    @Test
    @DisplayName("A name longer than the column is a 400, not a constraint violation misreported as 409")
    void overlongNameIsValidationError() {
        var r = api.post("/api/auth/signup", null, Map.of(
                "name", "n".repeat(121),
                "email", "long-" + UUID.randomUUID() + "@example.test",
                "password", "integration-pass"));

        assertThat(r.status()).isEqualTo(400);
    }
}
