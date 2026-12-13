package com.voidkey.backend.agent.nlp;

import java.util.*;

/**
 * TF-IDF with smoothed IDF: idf(t) = ln((1 + N) / (1 + df(t))) + 1.
 *
 * Why smoothed, and why each +1 is there:
 *  - (1 + df) in the denominator avoids dividing by zero for a word never seen in fit().
 *  - (1 + N) in the numerator pairs with it, as if one extra document contained every
 *    word once. Without it, a word in every document gives ln(N / (N + 1)) < 0, and a
 *    word in N-1 documents gives ln(1) = 0, so it vanishes from the vector entirely.
 *  - The trailing + 1 keeps a word that appears in every document at weight 1, not 0:
 *    common words should count for less, not disappear.
 * This is the same formula scikit-learn uses with smooth_idf=True.
 *
 * A word not seen during fit() is treated as df = 0 (the rarest possible word), so it
 * keeps a weight instead of silently being zeroed. "Unknown" is not "uninformative".
 *
 * Instances are not thread-safe: fit() replaces internal state. Create one per analysis.
 */
public class TfIdfVectorizer {

    private final Tokenizer tokenizer = new Tokenizer();
    private Map<String, Double> idfScores = new HashMap<>();
    private int totalDocuments = 0;

    public void fit(List<String> corpus) {
        Map<String, Integer> docCountMap = new HashMap<>();
        int documents = corpus == null ? 0 : corpus.size();

        if (corpus != null) {
            for (String document : corpus) {
                for (String token : new HashSet<>(tokenizer.tokenize(document))) {
                    docCountMap.merge(token, 1, Integer::sum);
                }
            }
        }

        Map<String, Double> newIdfScores = new HashMap<>();
        for (Map.Entry<String, Integer> entry : docCountMap.entrySet()) {
            newIdfScores.put(entry.getKey(), smoothedIdf(documents, entry.getValue()));
        }

        this.idfScores = newIdfScores;
        this.totalDocuments = documents;
    }

    private static double smoothedIdf(int totalDocuments, int docsContainingWord) {
        return Math.log((1.0 + totalDocuments) / (1.0 + docsContainingWord)) + 1.0;
    }

    public TextVector transform(String text) {
        if (text == null || text.isBlank()) {
            return new TextVector(Collections.emptyMap());
        }

        List<String> tokens = tokenizer.tokenize(text);
        if (tokens.isEmpty()) {
            return new TextVector(Collections.emptyMap());
        }

        double totalWordsInText = tokens.size();

        Map<String, Double> tfMap = new HashMap<>();
        for (String token : tokens) {
            tfMap.merge(token, 1.0, Double::sum);
        }

        double unseenWordIdf = smoothedIdf(totalDocuments, 0);
        Map<String, Double> tfIdfVector = new HashMap<>();
        for (Map.Entry<String, Double> entry : tfMap.entrySet()) {
            String word = entry.getKey();
            double tf = entry.getValue() / totalWordsInText;
            double idf = idfScores.getOrDefault(word, unseenWordIdf);
            tfIdfVector.put(word, tf * idf);
        }

        return new TextVector(tfIdfVector);
    }
}
