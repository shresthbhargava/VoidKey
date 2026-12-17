package com.voidkey.backend.agent.core;

import com.voidkey.backend.agent.classifier.NaiveBayesClassifier;
import com.voidkey.backend.agent.nlp.CosineSimilarity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentOrchestratorTest {

    private AgentOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new AgentOrchestrator(new CosineSimilarity(), new NaiveBayesClassifier());
    }

    private static Map<AgentActionType, Double> mergeWeight(double w) {
        Map<AgentActionType, Double> weights = new EnumMap<>(AgentActionType.class);
        weights.put(AgentActionType.SUGGEST_MERGE, w);
        return weights;
    }

    @Test
    @DisplayName("Duplicate answers made of words outside any training corpus are still suggested for merge")
    void flagsDuplicatesWithNoTrainingVocabulary() {
        List<String> answers = List.of(
                "The canteen food quality is very poor",
                "Parking lot is flooded again",
                "The canteen food quality is very poor"
        );

        List<AgentDecision> decisions = orchestrator.analyze(answers, Map.of());

        assertEquals(1, decisions.size(), decisions.toString());
        assertEquals(AgentActionType.SUGGEST_MERGE, decisions.get(0).actionType());
        assertEquals(1.0, decisions.get(0).rawScore(), 1e-9);
    }

    @Test
    @DisplayName("Merge targets are ordered canonically, independent of answer order")
    void mergeTargetsAreCanonicallyOrdered() {
        String x = "Need dark mode docs";
        String y = "Need dark mode docs please";

        List<AgentDecision> forward = orchestrator.analyze(List.of(x, y), mergeWeight(0.9));
        List<AgentDecision> reversed = orchestrator.analyze(List.of(y, x), mergeWeight(0.9));

        assertEquals(1, forward.size(), forward.toString());
        assertEquals(forward.get(0).targets(), reversed.get(0).targets());
    }

    @Test
    @DisplayName("Short answers like an age are never suggested as duplicates")
    void shortAnswersAreNotComparedForDuplicates() {
        List<String> answers = List.of("54", "54", "Atorvastatin 20 mg", "Atorvastatin 20 mg");

        List<AgentDecision> merges = orchestrator.analyze(answers, mergeWeight(0.9)).stream()
                .filter(d -> d.actionType() == AgentActionType.SUGGEST_MERGE)
                .toList();

        assertTrue(merges.isEmpty(), merges.toString());
        assertFalse(AgentOrchestrator.longEnoughToCompare("Atorvastatin 20 mg"));
        assertTrue(AgentOrchestrator.longEnoughToCompare("Need dark mode docs"));
    }

    @Test
    @DisplayName("Weight update is multiplicative and clamped")
    void nextWeightIsClamped() {
        assertEquals(0.45, AgentOrchestrator.nextWeight(0.5, false), 1e-9);
        assertEquals(0.55, AgentOrchestrator.nextWeight(0.5, true), 1e-9);
        assertEquals(AgentOrchestrator.MAX_WEIGHT, AgentOrchestrator.nextWeight(0.9, true), 1e-9);
        assertEquals(AgentOrchestrator.MIN_WEIGHT, AgentOrchestrator.nextWeight(0.05, false), 1e-9);
    }

    @Test
    @DisplayName("Proves adaptive learning loop: suggestion is surfaced, rejected, and suppressed after threshold drop")
    void adaptiveLearningLoopSuppressesRejectedSuggestions() {
        List<String> answers = List.of("Need dark mode docs", "Need dark mode docs");

        double weight = AgentOrchestrator.DEFAULT_WEIGHT;
        List<AgentDecision> initial = orchestrator.analyze(answers, mergeWeight(weight));
        assertFalse(initial.isEmpty(), "Should surface merge suggestion initially");
        assertEquals(AgentActionType.SUGGEST_MERGE, initial.get(0).actionType());

        weight = AgentOrchestrator.nextWeight(weight, false);
        weight = AgentOrchestrator.nextWeight(weight, false);
        assertEquals(0.405, weight, 1e-9);
        assertFalse(orchestrator.analyze(answers, mergeWeight(weight)).isEmpty(),
                "Should still surface when 1.0 * 0.405 > 0.4");

        weight = AgentOrchestrator.nextWeight(weight, false);
        assertEquals(0.3645, weight, 1e-9);
        assertTrue(orchestrator.analyze(answers, mergeWeight(weight)).isEmpty(),
                "Suppressed once 1.0 * 0.3645 falls below the 0.4 surface threshold");
    }
}
