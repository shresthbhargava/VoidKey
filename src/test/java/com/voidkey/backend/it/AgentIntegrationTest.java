package com.voidkey.backend.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Findings #1 end-to-end, #4 (per-form weights, feedback ownership) and #5 (duplicate decisions). */
class AgentIntegrationTest extends MockedSearchIntegrationTest {

    private static final String DUP = "The canteen food quality is very poor";

    @Autowired JdbcTemplate jdbc;

    String owner;
    long formA;
    long qA;
    long formB;
    long qB;

    @BeforeEach
    void setUpForms() {
        owner = api.signupFreshUser();

        formA = api.createForm(owner, "Form A");
        qA = api.addQuestion(owner, formA, "PARAGRAPH", "Feedback", false);
        api.publish(owner, formA);

        // Same owner on purpose: ownership of form A passes, so only the decision's own
        // form_id can stop feedback from crossing forms.
        formB = api.createForm(owner, "Form B");
        qB = api.addQuestion(owner, formB, "PARAGRAPH", "Feedback", false);
        api.publish(owner, formB);
    }

    void submit(long form, long question, String text) {
        ApiClient.expect(200, api.submit(form, Map.of(question, text)));
    }

    List<JsonNode> analyze(long form) {
        var r = api.post("/api/forms/" + form + "/agent/analyze", owner, Map.of());
        ApiClient.expect(200, r);
        return StreamSupport.stream(r.body().spliterator(), false).toList();
    }

    static List<JsonNode> merges(List<JsonNode> decisions) {
        return decisions.stream().filter(d -> "SUGGEST_MERGE".equals(d.get("actionType").asText())).toList();
    }

    ApiClient.Response feedback(long form, long decisionId, boolean accepted) {
        return api.patch("/api/forms/" + form + "/agent/decisions/" + decisionId + "/feedback",
                owner, Map.of("accepted", accepted));
    }

    long mergeDecisionsInDb(long form) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM agent_decisions WHERE form_id = ? AND action_type = 'SUGGEST_MERGE'",
                Long.class, form);
    }

    Double mergeWeight(long form) {
        List<Double> w = jdbc.queryForList(
                "SELECT weight FROM agent_form_action_weights WHERE form_id = ? AND action_type = 'SUGGEST_MERGE'",
                Double.class, form);
        return w.isEmpty() ? null : w.get(0);
    }

    // ---- #1 ----------------------------------------------------------------

    @Test
    @DisplayName("#1 Identical real-world answers are suggested for merge with similarity 1.0")
    void duplicateAnswersDetected() {
        submit(formA, qA, DUP);
        submit(formA, qA, "Parking lot is flooded again");
        submit(formA, qA, DUP);

        List<JsonNode> merges = merges(analyze(formA));

        assertThat(merges).hasSize(1);
        assertThat(merges.get(0).get("rawScore").asDouble()).isCloseTo(1.0, within(1e-9));
    }

    @Test
    @DisplayName("GET decisions lists saved pending suggestions without re-running the check")
    void pendingDecisionsAreListed() {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);
        long id = merges(analyze(formA)).get(0).get("id").asLong();

        var r = api.get("/api/forms/" + formA + "/agent/decisions", owner);
        ApiClient.expect(200, r);
        List<JsonNode> listed = StreamSupport.stream(r.body().spliterator(), false).toList();
        assertThat(merges(listed)).hasSize(1);
        assertThat(merges(listed).get(0).get("id").asLong()).isEqualTo(id);

        ApiClient.expect(204, feedback(formA, id, true));
        var after = api.get("/api/forms/" + formA + "/agent/decisions", owner);
        ApiClient.expect(200, after);
        assertThat(merges(StreamSupport.stream(after.body().spliterator(), false).toList())).isEmpty();
    }

    @Test
    @DisplayName("GET decisions is owner-only")
    void pendingDecisionsAreOwnerOnly() {
        String stranger = api.signupFreshUser();
        var r = api.get("/api/forms/" + formA + "/agent/decisions", stranger);
        assertThat(r.status()).isIn(403, 404);
    }

    // ---- #5 ----------------------------------------------------------------

    @Test
    @DisplayName("#5 Re-running analyze does not create duplicate PENDING decisions")
    void reanalyzeIsIdempotent() {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);

        List<JsonNode> first = merges(analyze(formA));
        List<JsonNode> second = merges(analyze(formA));

        assertThat(first).hasSize(1);
        assertThat(second).hasSize(1);
        assertThat(second.get(0).get("id").asLong()).isEqualTo(first.get(0).get("id").asLong());
        assertThat(mergeDecisionsInDb(formA)).isEqualTo(1);
    }

    @Test
    @DisplayName("#5 Concurrent analyze calls still produce exactly one decision (enforced by the DB index)")
    void concurrentAnalyzeDoesNotDuplicate() throws Exception {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);

        List<Integer> statuses = runConcurrently(8,
                i -> api.post("/api/forms/" + formA + "/agent/analyze", owner, Map.of()).status());

        assertThat(statuses).containsOnly(200);
        assertThat(mergeDecisionsInDb(formA)).isEqualTo(1);
    }

    @Test
    @DisplayName("#5 A rejected suggestion is not re-created as PENDING by the next analyze")
    void rejectedSuggestionStaysRejected() {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);
        long id = merges(analyze(formA)).get(0).get("id").asLong();

        ApiClient.expect(204, feedback(formA, id, false));

        assertThat(merges(analyze(formA))).isEmpty();
        assertThat(mergeDecisionsInDb(formA)).isEqualTo(1);
    }

    // ---- #4 ----------------------------------------------------------------

    @Test
    @DisplayName("#4 Feedback via form A on a decision that belongs to form B is 404 and changes nothing")
    void feedbackCannotCrossForms() {
        submit(formB, qB, DUP);
        submit(formB, qB, DUP);
        long decisionOfB = merges(analyze(formB)).get(0).get("id").asLong();

        var r = feedback(formA, decisionOfB, false);

        assertThat(r.status()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT status FROM agent_decisions WHERE id = ?", String.class, decisionOfB))
                .isEqualTo("PENDING");
        assertThat(mergeWeight(formA)).isNull();
        assertThat(mergeWeight(formB)).isNull();
    }

    @Test
    @DisplayName("#4 Feedback can be given once; a second attempt is 409 and does not move the weight again")
    void feedbackIsOneShot() {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);
        long id = merges(analyze(formA)).get(0).get("id").asLong();

        ApiClient.expect(204, feedback(formA, id, false));
        var second = feedback(formA, id, false);

        assertThat(second.status()).isEqualTo(409);
        assertThat(mergeWeight(formA)).isCloseTo(0.45, within(1e-9));
    }

    @Test
    @DisplayName("#4 One form's feedback changes only that form's weight")
    void weightsArePerForm() {
        submit(formA, qA, DUP);
        submit(formA, qA, DUP);
        submit(formB, qB, DUP);
        submit(formB, qB, DUP);
        long idA = merges(analyze(formA)).get(0).get("id").asLong();

        ApiClient.expect(204, feedback(formA, idA, false));

        assertThat(mergeWeight(formA)).isCloseTo(0.45, within(1e-9));
        assertThat(mergeWeight(formB)).isNull(); // B still uses the default 0.5
        assertThat(merges(analyze(formB))).hasSize(1);
    }

    @Test
    @DisplayName("#4 Concurrent feedback on one form loses no updates (atomic upsert, not read-modify-write)")
    void concurrentFeedbackLosesNoUpdates() throws Exception {
        List<String> texts = List.of(
                "canteen food is cold", "parking lot is flooded", "wifi in library slow",
                "lecture recordings come late", "hostel heater is broken");
        for (String t : texts) {
            submit(formA, qA, t);
            submit(formA, qA, t);
        }
        List<Long> ids = merges(analyze(formA)).stream().map(d -> d.get("id").asLong()).toList();
        assertThat(ids).hasSize(texts.size());

        List<Integer> statuses = runConcurrently(ids.size(), i -> feedback(formA, ids.get(i), false).status());

        assertThat(statuses).containsOnly(204);
        assertThat(mergeWeight(formA)).isCloseTo(0.5 * Math.pow(0.9, ids.size()), within(1e-9));
    }

    // ---- helpers -----------------------------------------------------------

    /** Runs n tasks so they start at the same instant, maximising overlap. */
    static <T> List<T> runConcurrently(int n, java.util.function.IntFunction<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch startGate = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    startGate.await();
                    return task.apply(index);
                }));
            }
            startGate.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
