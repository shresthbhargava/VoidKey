package com.voidkey.backend.agent.core;

import com.voidkey.backend.agent.classifier.NaiveBayesClassifier;
import com.voidkey.backend.agent.nlp.CosineSimilarity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AgentOrchestratorTest {

    private AgentOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new AgentOrchestrator(new CosineSimilarity(), new NaiveBayesClassifier());
    }

    @Test
    @DisplayName("Duplicate answers made of words outside any training corpus are still suggested for merge")
    void flagsDuplicatesWithNoTrainingVocabulary() {
        List<String> answers = List.of(
                "The canteen food quality is very poor",
                "Parking lot is flooded again",
                "The canteen food quality is very poor"
        );

        List<AgentDecision> decisions = orchestrator.analyze(answers);

        assertEquals(1, decisions.size(), decisions.toString());
        assertEquals(AgentActionType.SUGGEST_MERGE, decisions.get(0).actionType());
        assertEquals(1.0, decisions.get(0).rawScore(), 1e-9);
    }

    @Test
    @DisplayName("Proves adaptive learning loop: suggestion is surfaced, rejected, and suppressed after threshold drop")
    void testAdaptiveLearningLoopSuppressesRejectedSuggestions() {
        List<String> submissionAnswers = List.of("Need dark mode docs", "Need dark mode docs");

        assertEquals(0.5, orchestrator.getConfidenceWeight(AgentActionType.SUGGEST_MERGE), 0.0001);

        List<AgentDecision> initialDecisions = orchestrator.analyze(submissionAnswers);
        assertFalse(initialDecisions.isEmpty(), "Should surface merge suggestion initially");
        assertEquals(AgentActionType.SUGGEST_MERGE, initialDecisions.get(0).actionType());

        orchestrator.recordFeedback(AgentActionType.SUGGEST_MERGE, false);
        orchestrator.recordFeedback(AgentActionType.SUGGEST_MERGE, false);
        assertEquals(0.405, orchestrator.getConfidenceWeight(AgentActionType.SUGGEST_MERGE), 0.0001);
        assertFalse(orchestrator.analyze(submissionAnswers).isEmpty(), "Should still surface when 1.0 * 0.405 > 0.4");

        orchestrator.recordFeedback(AgentActionType.SUGGEST_MERGE, false);
        assertEquals(0.3645, orchestrator.getConfidenceWeight(AgentActionType.SUGGEST_MERGE), 0.0001);
        assertTrue(orchestrator.analyze(submissionAnswers).isEmpty(),
                "Suppressed once 1.0 * 0.3645 falls below the 0.4 surface threshold");
    }
}
