package com.voidkey.backend.it;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/** Deleting a form removes it and everything collected with it, and only its owner can. */
class FormDeletionIntegrationTest extends MockedSearchIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    String owner;
    long form;
    long keep;
    long question;

    long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @BeforeEach
    void setUpForms() {
        owner = api.signupFreshUser();
        form = api.createForm(owner, "To be deleted");
        question = api.addQuestion(owner, form, "PARAGRAPH", "Feedback", false);
        api.publish(owner, form);
        // Same pattern as AgentIntegrationTest: two identical answers and one different one give a merge flag.
        ApiClient.expect(200, api.submit(form, Map.of(question, AgentIntegrationTest.DUP)));
        ApiClient.expect(200, api.submit(form, Map.of(question, "Parking lot is flooded again")));
        ApiClient.expect(200, api.submit(form, Map.of(question, AgentIntegrationTest.DUP)));
        ApiClient.expect(200, api.post("/api/forms/" + form + "/agent/analyze", owner, Map.of()));

        keep = api.createForm(owner, "Keep me");
        api.addQuestion(owner, keep, "SHORT_TEXT", "Name", false);
    }

    @Test
    @DisplayName("The owner deletes a form: 204, and its questions, responses, answers and flags are gone")
    void ownerDeletes() {
        assertThat(count("SELECT count(*) FROM responses WHERE form_id = ?", form)).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM agent_decisions WHERE form_id = ?", form)).isPositive();

        ApiClient.expect(204, api.delete("/api/forms/" + form, owner));

        assertThat(count("SELECT count(*) FROM forms WHERE id = ?", form)).isZero();
        assertThat(count("SELECT count(*) FROM questions WHERE form_id = ?", form)).isZero();
        assertThat(count("SELECT count(*) FROM responses WHERE form_id = ?", form)).isZero();
        assertThat(count("SELECT count(*) FROM answers WHERE question_id = ?", question)).isZero();
        assertThat(count("SELECT count(*) FROM agent_decisions WHERE form_id = ?", form)).isZero();

        // The owner's other form is untouched.
        assertThat(count("SELECT count(*) FROM questions WHERE form_id = ?", keep)).isEqualTo(1);
        List<Long> listed = api.get("/api/forms", owner).body().findValues("id").stream().map(n -> n.asLong()).toList();
        assertThat(listed).contains(keep).doesNotContain(form);

        verify(answerSearchRepository, timeout(2000)).deleteByFormId(form);
    }

    @Test
    @DisplayName("After deletion the builder, public link and submit all return 404")
    void deletedFormIsGone() {
        ApiClient.expect(204, api.delete("/api/forms/" + form, owner));

        assertThat(api.get("/api/forms/" + form, owner).status()).isEqualTo(404);
        assertThat(api.get("/api/forms/" + form + "/public", null).status()).isEqualTo(404);
        assertThat(api.submit(form, Map.of(question, "late answer")).status()).isEqualTo(404);
        assertThat(api.delete("/api/forms/" + form, owner).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("Someone else can't delete the form, and it survives")
    void notOwnerCannotDelete() {
        String stranger = api.signupFreshUser();
        assertThat(api.delete("/api/forms/" + form, stranger).status()).isIn(403, 404);
        assertThat(api.delete("/api/forms/" + form, null).status()).isEqualTo(401);
        assertThat(count("SELECT count(*) FROM responses WHERE form_id = ?", form)).isEqualTo(3);
    }
}
