package com.voidkey.backend.agent.core;

import com.voidkey.backend.agent.classifier.NaiveBayesClassifier;
import com.voidkey.backend.agent.classifier.TrainingExample;
import com.voidkey.backend.agent.nlp.CosineSimilarity;
import com.voidkey.backend.form.Answer;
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

    // Stateless and read-only after construction, so one instance is shared by all requests.
    private final AgentOrchestrator orchestrator;

    public AgentService(AgentDecisionRepository decisionRepository,
                        AgentActionWeightRepository weightRepository,
                        SubmittedResponseRepository responseRepository) {
        this.decisionRepository = decisionRepository;
        this.weightRepository = weightRepository;
        this.responseRepository = responseRepository;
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

    @Transactional
    public List<AgentDecisionEntity> analyzeForm(Long formId) {
        List<SubmittedResponse> responses = responseRepository.findByFormIdWithAnswers(formId);
        if (responses == null || responses.isEmpty()) {
            return List.of();
        }

        List<String> answers = responses.stream()
                .filter(r -> r.getAnswers() != null)
                .flatMap(r -> r.getAnswers().stream())
                .map(Answer::getValue)
                .filter(Objects::nonNull)
                .filter(a -> !a.isBlank())
                .collect(Collectors.toList());

        if (answers.isEmpty()) {
            return List.of();
        }

        List<AgentDecision> decisions = orchestrator.analyze(answers, weightsFor(formId));

        List<AgentDecisionEntity> savedEntities = new ArrayList<>();
        for (AgentDecision decision : decisions) {
            AgentDecisionEntity entity = AgentDecisionEntity.builder()
                    .formId(formId)
                    .actionType(decision.actionType())
                    .targets(decision.targets())
                    .rawScore(decision.rawScore())
                    .adjustedScore(decision.adjustedScore())
                    .status(AgentDecisionStatus.PENDING)
                    .build();

            savedEntities.add(decisionRepository.save(entity));
        }

        return savedEntities;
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
}
