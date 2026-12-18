package com.voidkey.backend.form.dto;

import com.voidkey.backend.form.Question;
import com.voidkey.backend.form.QuestionOptions;
import com.voidkey.backend.logic.LogicEvaluator.LogicNode;

import java.util.List;

/**
 * logicJson is included so the builder can show a question's saved rule after a reload,
 * and the public form can hide questions whose rule is not met. Null means "always show".
 * options lists the choices of a multiple choice, checkbox or dropdown question (empty otherwise).
 */
public record QuestionResponse(Long id, String type, String label, boolean required, int orderIndex,
                               LogicNode logicJson, List<String> options) {
    public static QuestionResponse from(Question question) {
        return new QuestionResponse(
                question.getId(),
                question.getType().name(),
                question.getLabel(),
                question.isRequired(),
                question.getOrderIndex(),
                question.getLogicJson(),
                QuestionOptions.of(question)
        );
    }
}
