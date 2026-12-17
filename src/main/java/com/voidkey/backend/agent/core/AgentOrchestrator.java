package com.voidkey.backend.agent.core;

import com.voidkey.backend.agent.classifier.NaiveBayesClassifier;
import com.voidkey.backend.agent.nlp.CosineSimilarity;
import com.voidkey.backend.agent.nlp.TextVector;
import com.voidkey.backend.agent.nlp.TfIdfVectorizer;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateless reasoning step of the agent: given one form's answers and that form's
 * confidence weights, decide which suggestions to surface.
 *
 * It holds no mutable state, so one instance is safely shared by every request:
 *  - a fresh TfIdfVectorizer is fitted per call on the form's own answers, so IDF
 *    reflects that form's vocabulary and two concurrent analyses can't overwrite
 *    each other's fitted state;
 *  - confidence weights are passed in per form (persisted by AgentService), so one
 *    owner's feedback never changes what another owner's form surfaces.
 */
public class AgentOrchestrator {

    public static final double DEFAULT_WEIGHT = 0.5;
    public static final double MIN_WEIGHT = 0.05;
    public static final double MAX_WEIGHT = 0.95;
    public static final double ACCEPT_MULTIPLIER = 1.1;
    public static final double REJECT_MULTIPLIER = 0.9;

    private static final double SURFACE_THRESHOLD = 0.4;
    private static final double SIMILARITY_THRESHOLD = 0.8;

    /**
     * Answers shorter than this are never compared for duplicates. Short answers such as
     * an age ("54"), a yes/no or a drug name repeat naturally across different people, so
     * two of them matching says nothing about the reports being duplicates.
     */
    public static final int MIN_WORDS_FOR_DUPLICATE_CHECK = 4;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    private final CosineSimilarity similarity;
    private final NaiveBayesClassifier classifier;

    public AgentOrchestrator(CosineSimilarity similarity, NaiveBayesClassifier classifier) {
        this.similarity = similarity;
        this.classifier = classifier;
    }

    public List<AgentDecision> analyze(List<String> answers, Map<AgentActionType, Double> confidenceWeights) {
        if (answers == null || answers.isEmpty()) {
            return Collections.emptyList();
        }

        List<AgentDecision> candidates = new ArrayList<>();

        int n = answers.size();
        if (n >= 2) {
            TfIdfVectorizer vectorizer = new TfIdfVectorizer();
            vectorizer.fit(answers);

            List<TextVector> vectors = new ArrayList<>(n);
            for (String ans : answers) {
                vectors.add(vectorizer.transform(ans));
            }

            double mergeWeight = weightFor(confidenceWeights, AgentActionType.SUGGEST_MERGE);

            for (int i = 0; i < n; i++) {
                if (!longEnoughToCompare(answers.get(i))) continue;
                for (int j = i + 1; j < n; j++) {
                    if (!longEnoughToCompare(answers.get(j))) continue;
                    double simScore = similarity.compute(vectors.get(i), vectors.get(j));

                    if (simScore > SIMILARITY_THRESHOLD) {
                        double adjustedScore = simScore * mergeWeight;
                        if (adjustedScore > SURFACE_THRESHOLD) {
                            candidates.add(new AgentDecision(
                                    AgentActionType.SUGGEST_MERGE,
                                    simScore,
                                    adjustedScore,
                                    orderedPair(answers.get(i), answers.get(j))
                            ));
                        }
                    }
                }
            }
        }

        double spamWeight = weightFor(confidenceWeights, AgentActionType.FLAG_SPAM);

        for (String answer : answers) {
            String predictedLabel = classifier.predict(answer);
            if ("spam".equalsIgnoreCase(predictedLabel)) {
                double rawScore = 1.0;
                double adjustedScore = rawScore * spamWeight;

                if (adjustedScore > SURFACE_THRESHOLD) {
                    candidates.add(new AgentDecision(
                            AgentActionType.FLAG_SPAM,
                            rawScore,
                            adjustedScore,
                            List.of(answer)
                    ));
                }
            }
        }

        return candidates;
    }

    /** Pure function: the weight after one accept/reject, clamped to [MIN_WEIGHT, MAX_WEIGHT]. */
    public static double nextWeight(double oldWeight, boolean accepted) {
        double multiplier = accepted ? ACCEPT_MULTIPLIER : REJECT_MULTIPLIER;
        return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, oldWeight * multiplier));
    }

    /** True when the answer has enough words for a duplicate match to mean something. */
    public static boolean longEnoughToCompare(String answer) {
        if (answer == null) return false;
        Matcher m = WORD.matcher(answer);
        int words = 0;
        while (m.find()) {
            if (++words >= MIN_WORDS_FOR_DUPLICATE_CHECK) return true;
        }
        return false;
    }

    private static double weightFor(Map<AgentActionType, Double> weights, AgentActionType type) {
        if (weights == null) return DEFAULT_WEIGHT;
        return weights.getOrDefault(type, DEFAULT_WEIGHT);
    }

    // The same pair must always produce the same targets list, whatever order the
    // answers were loaded in, so a re-analysis can recognise a suggestion it already made.
    private static List<String> orderedPair(String a, String b) {
        return a.compareTo(b) <= 0 ? List.of(a, b) : List.of(b, a);
    }
}
