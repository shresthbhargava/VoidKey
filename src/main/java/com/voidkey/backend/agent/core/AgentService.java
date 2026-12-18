package com.voidkey.backend.agent.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voidkey.backend.agent.classifier.NaiveBayesClassifier;
import com.voidkey.backend.agent.classifier.TrainingExample;
import com.voidkey.backend.agent.nlp.CosineSimilarity;
import com.voidkey.backend.form.Answer;
import com.voidkey.backend.form.QuestionOptions;
import com.voidkey.backend.form.SubmittedResponse;
import com.voidkey.backend.form.SubmittedResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AgentService {

    private final AgentDecisionRepository decisionRepository;
    private final AgentActionWeightRepository weightRepository;
    private final SubmittedResponseRepository responseRepository;
    private final ObjectMapper objectMapper;

    // Stateless and read-only after construction, so one instance is shared by all requests.
    private final AgentOrchestrator orchestrator;

    public AgentService(AgentDecisionRepository decisionRepository,
                        AgentActionWeightRepository weightRepository,
                        SubmittedResponseRepository responseRepository,
                        ObjectMapper objectMapper) {
        this.decisionRepository = decisionRepository;
        this.weightRepository = weightRepository;
        this.responseRepository = responseRepository;
        this.objectMapper = objectMapper;
        this.orchestrator = new AgentOrchestrator(new CosineSimilarity(), trainedSpamClassifier());
    }

    // The labelled examples train only the spam classifier. They are no longer used as the
    // TF-IDF corpus: similarity is now fitted on each form's own answers per analysis.
    private static NaiveBayesClassifier trainedSpamClassifier() {
        NaiveBayesClassifier classifier = new NaiveBayesClassifier();
        classifier.train(List.of(
                new TrainingExample("Buy cheap Rolex watches now!", "spam"),
                new TrainingExample("Earn $5000 a day working from home", "spam"),
                new TrainingExample("Free crypto giveaway click link below", "spam"),
                new TrainingExample("Special discount offer limited time deals", "spam"),
                new TrainingExample("Need more clear dark mode docs", "genuine"),
                new TrainingExample("Form submission failed on mobile safari", "genuine"),
                new TrainingExample("Add webhook support for response triggers", "genuine"),
                new TrainingExample("The app is crashing whenever I upload a file", "genuine")
        ));
        return classifier;
    }

    /**
     * Runs the agent over a form's responses and returns the form's PENDING suggestions.
     * Idempotent: suggestions that already exist for this form (pending, accepted or
     * rejected) are not created again, so re-running /analyze never piles up duplicates
     * and a suggestion the owner rejected does not come back.
     */
    @Transactional
    public List<AgentDecisionEntity> analyzeForm(Long formId) {
        List<SubmittedResponse> responses = responseRepository.findByFormIdWithAnswers(formId);

        List<String> answers = responses.stream()
                .filter(r -> r.getAnswers() != null)
                .flatMap(r -> r.getAnswers().stream())
                // Picked options (multiple choice, checkboxes, dropdown) are not free text:
                // two people ticking the same boxes is expected, not a duplicate report.
                .filter(a -> !QuestionOptions.isChoice(a.getQuestion().getType()))
                .map(Answer::getValue)
                .filter(Objects::nonNull)
                .filter(a -> !a.isBlank())
                .collect(Collectors.toList());

        if (!answers.isEmpty()) {
            Set<DecisionKey> alreadyKnown = decisionRepository.findByFormId(formId).stream()
                    .map(d -> new DecisionKey(d.getActionType(), d.getTargets()))
                    .collect(Collectors.toCollection(HashSet::new));

            Instant now = Instant.now();
            for (AgentDecision decision : orchestrator.analyze(answers, weightsFor(formId))) {
                // add() returns false for a key seen before: already stored, or a repeat
                // within this run (three identical answers produce three identical pairs).
                if (alreadyKnown.add(new DecisionKey(decision.actionType(), decision.targets()))) {
                    decisionRepository.insertPendingIfAbsent(
                            formId,
                            decision.actionType().name(),
                            toJson(decision.targets()),
                            decision.rawScore(),
                            decision.adjustedScore(),
                            now);
                }
            }
        }

        return pendingDecisions(formId);
    }

    /**
     * The form's suggestions still waiting for review, without running a new check.
     * Merge suggestions between short answers (saved before short answers were skipped)
     * are left out, so an old "54" = "54" suggestion no longer shows.
     */
    @Transactional(readOnly = true)
    public List<AgentDecisionEntity> pendingDecisions(Long formId) {
        return decisionRepository.findByFormIdAndStatusOrderByIdAsc(formId, AgentDecisionStatus.PENDING).stream()
                .filter(d -> d.getActionType() != AgentActionType.SUGGEST_MERGE
                        || d.getTargets().stream().allMatch(AgentOrchestrator::longEnoughToCompare))
                .collect(Collectors.toList());
    }

    /**
     * Records the owner's verdict on one of THIS form's pending decisions and adapts this
     * form's weight for that action type.
     *
     * @throws DecisionNotFoundException        decision doesn't exist or belongs to another form
     * @throws DecisionAlreadyResolvedException feedback was already given
     */
    @Transactional
    public void recordFeedback(Long formId, Long decisionId, boolean accepted) {
        AgentDecisionEntity decision = decisionRepository.findByIdAndFormId(decisionId, formId)
                .orElseThrow(() -> new DecisionNotFoundException(decisionId));

        AgentDecisionStatus newStatus = accepted ? AgentDecisionStatus.ACCEPTED : AgentDecisionStatus.REJECTED;
        int resolved = decisionRepository.resolveIfPending(decisionId, formId, newStatus, Instant.now());
        if (resolved == 0) {
            throw new DecisionAlreadyResolvedException(decisionId);
        }

        weightRepository.applyFeedback(
                formId,
                decision.getActionType().name(),
                accepted ? AgentOrchestrator.ACCEPT_MULTIPLIER : AgentOrchestrator.REJECT_MULTIPLIER,
                AgentOrchestrator.DEFAULT_WEIGHT,
                AgentOrchestrator.MIN_WEIGHT,
                AgentOrchestrator.MAX_WEIGHT);
    }

    private Map<AgentActionType, Double> weightsFor(Long formId) {
        Map<AgentActionType, Double> weights = new EnumMap<>(AgentActionType.class);
        for (AgentActionWeightEntity w : weightRepository.findByFormId(formId)) {
            weights.put(w.getActionType(), w.getWeight());
        }
        return weights;
    }

    private String toJson(List<String> targets) {
        try {
            return objectMapper.writeValueAsString(targets);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise decision targets", e);
        }
    }

    private record DecisionKey(AgentActionType actionType, List<String> targets) {}
}
