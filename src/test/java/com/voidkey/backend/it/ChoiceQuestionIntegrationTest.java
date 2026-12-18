package com.voidkey.backend.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** Multiple choice, checkbox and dropdown questions: options are stored, returned and enforced. */
class ChoiceQuestionIntegrationTest extends MockedSearchIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    String owner;
    long form;
    long severity;   // multiple choice, required
    long symptoms;   // checkboxes
    long route;      // dropdown

    long addChoice(String type, String label, boolean required, List<String> options) {
        var r = api.post("/api/forms/" + form + "/questions", owner,
                Map.of("type", type, "label", label, "required", required, "options", options));
        ApiClient.expect(201, r);
        return r.body().get("id").asLong();
    }

    @BeforeEach
    void setUpForm() {
        owner = api.signupFreshUser();
        form = api.createForm(owner, "Adverse event");
        severity = addChoice("MULTIPLE_CHOICE", "Severity", true, List.of("Mild", "Moderate", "Severe"));
        symptoms = addChoice("CHECKBOXES", "Symptoms", false, List.of("Rash", "Nausea", "Headache"));
        route = addChoice("DROPDOWN", "Route", false, List.of("Oral", "Injection"));
        api.publish(owner, form);
    }

    JsonNode question(long id) {
        var r = api.get("/api/forms/" + form + "/public", null);
        ApiClient.expect(200, r);
        return StreamSupport.stream(r.body().get("questions").spliterator(), false)
                .filter(q -> q.get("id").asLong() == id).findFirst().orElseThrow();
    }

    String storedAnswer(long questionId) {
        return jdbc.queryForObject("SELECT value FROM answers WHERE question_id = ?", String.class, questionId);
    }

    @Test
    @DisplayName("Options are saved trimmed and returned with the question on the public form")
    void optionsAreReturned() {
        long q = addChoice("DROPDOWN", "Outcome", false, List.of("  Recovered ", "Not recovered"));
        JsonNode options = question(q).get("options");
        assertThat(options).hasSize(2);
        assertThat(options.get(0).asText()).isEqualTo("Recovered");
        assertThat(question(severity).get("options")).hasSize(3);
    }

    @Test
    @DisplayName("Non-choice questions come back with no options")
    void textQuestionsHaveNoOptions() {
        long q = api.addQuestion(owner, form, "SHORT_TEXT", "Notes", false);
        assertThat(question(q).get("options")).isEmpty();
    }

    @Test
    @DisplayName("A choice question needs at least two distinct, non-empty options")
    void badOptionsRejected() {
        for (List<String> bad : List.of(List.of("Only one"), List.of("Yes", " "), List.of("Yes", "yes"),
                List.of("Line\nbreak", "Other"))) {
            var r = api.post("/api/forms/" + form + "/questions", owner,
                    Map.of("type", "MULTIPLE_CHOICE", "label", "Q", "required", false, "options", bad));
            assertThat(r.status()).as(bad.toString()).isEqualTo(400);
            assertThat(r.body().get("error").asText()).isNotBlank();
        }
        var missing = api.post("/api/forms/" + form + "/questions", owner,
                Map.of("type", "CHECKBOXES", "label", "Q", "required", false));
        assertThat(missing.status()).isEqualTo(400);
    }

    @Test
    @DisplayName("Valid choices are stored; checkboxes are kept in option order, one per line")
    void validAnswersStored() {
        var r = api.submit(form, Map.of(severity, "Moderate", symptoms, "Headache\nRash", route, "Oral"));
        ApiClient.expect(200, r);
        assertThat(storedAnswer(severity)).isEqualTo("Moderate");
        assertThat(storedAnswer(symptoms)).isEqualTo("Rash\nHeadache");
        assertThat(storedAnswer(route)).isEqualTo("Oral");
    }

    @Test
    @DisplayName("An answer that isn't one of the options is rejected and nothing is stored")
    void unknownChoiceRejected() {
        for (Map<Long, String> bad : List.of(
                Map.of(severity, "Deadly"),
                Map.of(severity, "Mild", symptoms, "Rash\nFever"),
                Map.of(severity, "Mild", symptoms, "Rash\nRash"),
                Map.of(severity, "Mild", route, "oral"))) {
            var r = api.submit(form, bad);
            assertThat(r.status()).as(bad.toString()).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM responses WHERE form_id = ?", Long.class, form)).isZero();
    }

    @Test
    @DisplayName("Updating a choice question can replace its options")
    void optionsCanBeUpdated() {
        var r = api.put("/api/forms/" + form + "/questions/" + route, owner,
                Map.of("label", "Route", "required", false, "options", List.of("Oral", "Injection", "Topical")));
        ApiClient.expect(200, r);
        assertThat(r.body().get("options")).hasSize(3);

        var keep = api.put("/api/forms/" + form + "/questions/" + route, owner,
                Map.of("label", "Route taken", "required", false));
        ApiClient.expect(200, keep);
        assertThat(keep.body().get("options")).hasSize(3);
    }

    @Test
    @DisplayName("Matching checkbox picks are not flagged as duplicate reports")
    void choiceAnswersSkippedByDuplicateCheck() {
        var long4 = "Rash\nNausea\nHeadache";
        long q = addChoice("CHECKBOXES", "More symptoms", false, List.of("Rash", "Nausea", "Headache", "Dizziness"));
        String picks = "Rash\nNausea\nHeadache\nDizziness";
        ApiClient.expect(200, api.submit(form, Map.of(severity, "Mild", q, picks, symptoms, long4)));
        ApiClient.expect(200, api.submit(form, Map.of(severity, "Mild", q, picks, symptoms, long4)));

        var r = api.post("/api/forms/" + form + "/agent/analyze", owner, Map.of());
        ApiClient.expect(200, r);
        assertThat(r.body()).isEmpty();
    }

    @Test
    @DisplayName("A rule 'Symptoms is Rash' shows its question when Rash is one of the ticked boxes")
    void ruleOnCheckboxes() {
        long followUp = api.addQuestion(owner, form, "PARAGRAPH", "Describe the rash", true);
        var logic = Map.of("type", "RULE", "questionId", symptoms, "operator", "EQUALS", "expectedValue", "Rash");
        ApiClient.expect(200, api.put("/api/forms/" + form + "/questions/" + followUp + "/logic", owner, logic));

        // Rash ticked with another box: the follow-up is visible, so it's required.
        var missing = api.submit(form, Map.of(severity, "Mild", symptoms, "Rash\nNausea"));
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body().has(String.valueOf(followUp))).isTrue();

        // Rash not ticked: the follow-up stays hidden and isn't required.
        ApiClient.expect(200, api.submit(form, Map.of(severity, "Mild", symptoms, "Nausea")));
    }
}
