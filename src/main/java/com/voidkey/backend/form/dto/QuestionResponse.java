package com.voidkey.backend.form.dto;

import com.voidkey.backend.form.Question;
import com.voidkey.backend.logic.LogicEvaluator.LogicNode;

/**
 * logicJson is included so the builder can show a question's saved rule after a reload,
 * and the public form can hide questions whose rule is not met. Null means "always show".
 */
public record QuestionResponse(Long id, String type, String label, boolean required, int orderIndex,
                               LogicNode logicJson) {
    public static QuestionResponse from(Question question) {
        return new QuestionResponse(
                question.getId(),
                question.getType().name(),
                question.getLabel(),
                question.isRequired(),
                question.getOrderIndex(),
                question.getLogicJson()
        );
    }
}
