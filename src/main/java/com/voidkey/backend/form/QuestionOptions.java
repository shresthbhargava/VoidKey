package com.voidkey.backend.form;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.*;

/**
 * Answer options for choice questions (multiple choice, checkboxes, dropdown).
 *
 * They live in the question's config_json as {"options": ["...", "..."]}. A checkbox
 * answer is stored as the chosen options, one per line, in the order the options are
 * listed, so it stays readable in the responses table and in search.
 */
public final class QuestionOptions {

    public static final int MIN_OPTIONS = 2;
    public static final int MAX_OPTIONS = 50;
    public static final int MAX_OPTION_LENGTH = 200;
    public static final String CHECKBOX_SEPARATOR = "\n";

    private static final ObjectMapper JSON = new ObjectMapper();

    private QuestionOptions() {}

    public static boolean isChoice(QuestionType type) {
        return type == QuestionType.MULTIPLE_CHOICE || type == QuestionType.CHECKBOXES || type == QuestionType.DROPDOWN;
    }

    /** The question's options, or an empty list for non-choice questions. */
    public static List<String> of(Question question) {
        String config = question.getConfigJson();
        if (config == null || config.isBlank()) return List.of();
        try {
            JsonNode options = JSON.readTree(config).get("options");
            if (options == null || !options.isArray()) return List.of();
            return JSON.convertValue(options, new TypeReference<List<String>>() {});
        } catch (JsonProcessingException | IllegalArgumentException e) {
            return List.of();
        }
    }

    /**
     * Checks and tidies options sent by the form owner: trimmed, no blanks, no line breaks,
     * no repeats (ignoring case), between MIN_OPTIONS and MAX_OPTIONS.
     *
     * @throws InvalidQuestionException with a message the builder can show as-is
     */
    public static List<String> clean(List<String> raw) {
        if (raw == null) {
            throw new InvalidQuestionException("Add at least " + MIN_OPTIONS + " options.");
        }
        List<String> cleaned = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String option : raw) {
            String o = option == null ? "" : option.trim();
            if (o.isEmpty()) {
                throw new InvalidQuestionException("Options can't be empty.");
            }
            if (o.contains("\n") || o.contains("\r")) {
                throw new InvalidQuestionException("An option must fit on one line.");
            }
            if (o.length() > MAX_OPTION_LENGTH) {
                throw new InvalidQuestionException("Options can be at most " + MAX_OPTION_LENGTH + " characters.");
            }
            if (!seen.add(o.toLowerCase(Locale.ROOT))) {
                throw new InvalidQuestionException("\"" + o + "\" is listed twice.");
            }
            cleaned.add(o);
        }
        if (cleaned.size() < MIN_OPTIONS) {
            throw new InvalidQuestionException("Add at least " + MIN_OPTIONS + " options.");
        }
        if (cleaned.size() > MAX_OPTIONS) {
            throw new InvalidQuestionException("A question can have at most " + MAX_OPTIONS + " options.");
        }
        return cleaned;
    }

    public static String toConfigJson(List<String> options) {
        ObjectNode node = JSON.createObjectNode();
        node.putPOJO("options", options);
        try {
            return JSON.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store question options", e);
        }
    }

    /**
     * Checks a respondent's answer to a choice question and returns it in stored form.
     *
     * @return the answer to store, or null if it isn't one of the question's options
     */
    public static String normalizeAnswer(Question question, String answer) {
        List<String> options = of(question);
        if (question.getType() != QuestionType.CHECKBOXES) {
            return options.contains(answer) ? answer : null;
        }
        Set<String> chosen = new HashSet<>();
        for (String part : answer.split(CHECKBOX_SEPARATOR, -1)) {
            if (part.isEmpty()) continue;
            if (!options.contains(part) || !chosen.add(part)) return null;
        }
        if (chosen.isEmpty()) return null;
        // Store in the order the options are listed, whatever order they were ticked in.
        return String.join(CHECKBOX_SEPARATOR, options.stream().filter(chosen::contains).toList());
    }
}
