package com.voidkey.backend.agent.nlp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TfIdfVectorizerTest {

    private static final String DUPLICATE = "The canteen food quality is very poor";
    private static final List<String> FILLER = List.of(
            "Parking lot is flooded again",
            "Wifi keeps dropping in the library",
            "Lecture recordings are uploaded late",
            "Hostel water heater broken since monday"
    );

    private final CosineSimilarity similarity = new CosineSimilarity();

    @Test
    void similarTextsScoreHigherThanDissimilarText() {
        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(List.of(
                "the service was great and fast",
                "terrible wait times and bad service",
                "great service, would come again"
        ));

        TextVector v1 = vectorizer.transform("great service");
        TextVector v2 = vectorizer.transform("would come again, great service");
        TextVector v3 = vectorizer.transform("terrible wait times");

        assertTrue(similarity.compute(v1, v2) > similarity.compute(v1, v3),
                "Texts sharing 'great service' must be closer than an unrelated text");
    }

    // Regression for the bug where a form with N answers fitted its own IDF and a word
    // appearing in N-1 of them got IDF log(N/(1+(N-1))) = 0, so two identical answers
    // on a 3-response form scored 0.0. Every form size must give identical answers ~1.0.
    @ParameterizedTest(name = "form with {0} responses")
    @ValueSource(ints = {2, 3, 4, 5, 6})
    @DisplayName("Identical answers score 1.0 when fitted on the form's own answers, at every form size")
    void identicalAnswersScoreOneAtEveryFormSize(int formSize) {
        List<String> answers = new ArrayList<>(List.of(DUPLICATE, DUPLICATE));
        answers.addAll(FILLER.subList(0, formSize - 2));

        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(answers);

        double score = similarity.compute(vectorizer.transform(DUPLICATE), vectorizer.transform(DUPLICATE));
        assertEquals(1.0, score, 1e-9);
    }

    @Test
    @DisplayName("IDF stays positive even for a word that appears in every document")
    void idfIsPositiveForWordsInEveryDocument() {
        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(List.of("food bad", "food late", "food cold"));

        TextVector v = vectorizer.transform("food");
        assertTrue(v.weights().get("food") > 0,
                "A common word should weigh less, never zero or negative: " + v.weights());
    }

    @Test
    @DisplayName("Rarer words weigh more than common ones")
    void rareWordsWeighMoreThanCommonWords() {
        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(List.of("food bad", "food late", "food cold"));

        TextVector v = vectorizer.transform("food bad");
        assertTrue(v.weights().get("bad") > v.weights().get("food"), v.weights().toString());
    }

    // The original bug: fitted on an unrelated corpus, unseen words defaulted to 0 and
    // two identical sentences scored 0.000.
    @Test
    @DisplayName("Words never seen during fit still carry weight, so identical unseen text scores 1.0")
    void unseenWordsAreNotZeroed() {
        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(List.of("Buy cheap Rolex watches now", "Add webhook support for response triggers"));

        TextVector v = vectorizer.transform(DUPLICATE);
        assertTrue(v.weights().values().stream().allMatch(w -> w > 0), v.weights().toString());
        assertEquals(1.0, similarity.compute(v, vectorizer.transform(DUPLICATE)), 1e-9);
    }

    @Test
    @DisplayName("Unrelated answers that only share a couple of words do not look like duplicates")
    void unrelatedAnswersSharingTwoWordsAreNotDuplicates() {
        List<String> answers = List.of(
                "The canteen food is poor, need docs",
                "Parking lot is flooded again, need docs",
                "Wifi keeps dropping in the library"
        );
        TfIdfVectorizer vectorizer = new TfIdfVectorizer();
        vectorizer.fit(answers);

        double score = similarity.compute(vectorizer.transform(answers.get(0)), vectorizer.transform(answers.get(1)));
        assertTrue(score < 0.8, "Must stay under the merge threshold, was " + score);
    }
}
