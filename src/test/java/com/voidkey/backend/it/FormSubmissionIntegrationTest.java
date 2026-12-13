package com.voidkey.backend.it;

import com.voidkey.backend.form.Form;
import com.voidkey.backend.form.FormService;
import com.voidkey.backend.form.FormSubmissionService;
import com.voidkey.backend.search.AnswerDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Findings #2 (untrusted submissions) and #3 (Elasticsearch write inside the transaction). */
class FormSubmissionIntegrationTest extends MockedSearchIntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired FormService formService;
    @Autowired FormSubmissionService submissionService;
    @Autowired PlatformTransactionManager transactionManager;

    String owner;
    long formA;
    long nameQ;      // required
    long commentQ;   // optional
    long formB;
    long formBQ;

    @BeforeEach
    void setUpForms() {
        owner = api.signupFreshUser();

        formA = api.createForm(owner, "Canteen feedback");
        nameQ = api.addQuestion(owner, formA, "SHORT_TEXT", "Name", true);
        commentQ = api.addQuestion(owner, formA, "PARAGRAPH", "Comment", false);
        api.publish(owner, formA);

        formB = api.createForm(owner, "Other form");
        formBQ = api.addQuestion(owner, formB, "SHORT_TEXT", "Anything", false);
        api.publish(owner, formB);
    }

    long responsesFor(long formId) {
        return jdbc.queryForObject("SELECT count(*) FROM responses WHERE form_id = ?", Long.class, formId);
    }

    // ---- #2 ----------------------------------------------------------------

    @Test
    @DisplayName("#2 Submitting to a DRAFT form is rejected with 409 and stores nothing")
    void draftFormRejected() {
        long draft = api.createForm(owner, "Not published yet");
        long q = api.addQuestion(owner, draft, "SHORT_TEXT", "Q", false);

        var r = api.submit(draft, Map.of(q, "hello"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(responsesFor(draft)).isZero();
    }

    @Test
    @DisplayName("#2 An answer keyed to another form's question is rejected; nothing is stored on either form")
    void foreignQuestionRejected() {
        var r = api.submit(formA, Map.of(nameQ, "Asha", formBQ, "smuggled into form B's question"));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().has(String.valueOf(formBQ))).isTrue();
        assertThat(responsesFor(formA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM answers WHERE question_id = ?", Long.class, formBQ)).isZero();
    }

    @Test
    @DisplayName("#2 A non-existent question id is rejected, not treated as visible")
    void unknownQuestionRejected() {
        var r = api.submit(formA, Map.of(nameQ, "Asha", 987654321L, "x"));

        assertThat(r.status()).isEqualTo(400);
        assertThat(responsesFor(formA)).isZero();
    }

    @Test
    @DisplayName("#2 Missing required answer is rejected")
    void requiredEnforced() {
        var r = api.submit(formA, Map.of(commentQ, "no name given"));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().get(String.valueOf(nameQ)).asText()).isEqualTo("This question is required");
        assertThat(responsesFor(formA)).isZero();
    }

    @Test
    @DisplayName("#2 Over-long answer is rejected")
    void lengthEnforced() {
        var r = api.submit(formA, Map.of(nameQ, "x".repeat(FormSubmissionService.MAX_ANSWER_LENGTH + 1)));

        assertThat(r.status()).isEqualTo(400);
        assertThat(responsesFor(formA)).isZero();
    }

    // ---- #3 ----------------------------------------------------------------

    @Test
    @DisplayName("#3 A valid submission is committed, then indexed with the committed answer ids")
    void validSubmissionIndexedAfterCommit() {
        var r = api.submit(formA, Map.of(nameQ, "Asha", commentQ, "Food is cold"));

        assertThat(r.status()).isEqualTo(200);
        assertThat(responsesFor(formA)).isEqualTo(1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<AnswerDocument>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(answerSearchRepository).saveAll(captor.capture());
        List<String> indexedIds = StreamSupport.stream(captor.getValue().spliterator(), false)
                .map(AnswerDocument::getId).toList();

        List<String> dbIds = jdbc.queryForList(
                "SELECT a.id::text FROM answers a JOIN responses r ON r.id = a.response_id WHERE r.form_id = ?",
                String.class, formA);
        assertThat(indexedIds).containsExactlyInAnyOrderElementsOf(dbIds);
    }

    @Test
    @DisplayName("#3 Elasticsearch failing does NOT roll back the Postgres save")
    void searchFailureDoesNotRollBackSubmission() {
        when(answerSearchRepository.saveAll(any())).thenThrow(new RuntimeException("Elasticsearch is down"));

        var r = api.submit(formA, Map.of(nameQ, "Asha"));

        assertThat(r.status()).isEqualTo(200);
        assertThat(responsesFor(formA)).isEqualTo(1);
        verify(answerSearchRepository).saveAll(any()); // the failure path really ran
    }

    @Test
    @DisplayName("#3 A submission whose transaction rolls back is never indexed (no orphan search documents)")
    void rolledBackSubmissionIsNeverIndexed() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Form form = formService.getFormWithQuestionsPublic(formA);
            submissionService.saveSubmission(form, Map.of(nameQ, "Asha"));
            status.setRollbackOnly(); // stands in for a commit failure after the save
        });

        assertThat(responsesFor(formA)).isZero();
        verify(answerSearchRepository, never()).saveAll(any());
    }
}
