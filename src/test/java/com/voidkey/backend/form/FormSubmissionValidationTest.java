package com.voidkey.backend.form;

import com.voidkey.backend.agent.core.AgentService;
import com.voidkey.backend.logic.LogicEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class FormSubmissionValidationTest {

    private FormSubmissionService service;
    private Form form;
    private Question name;      // required
    private Question likes;     // optional
    private Question why;       // required, only visible when likes == "yes"

    @BeforeEach
    void setUp() {
        service = new FormSubmissionService(
                mock(SubmittedResponseRepository.class),
                mock(ApplicationEventPublisher.class),
                mock(AgentService.class));

        form = Form.builder().id(1L).status(FormStatus.PUBLISHED).build();
        name = Question.builder().id(10L).form(form).type(QuestionType.SHORT_TEXT).label("Name").required(true).build();
        likes = Question.builder().id(11L).form(form).type(QuestionType.SHORT_TEXT).label("Like it?").build();
        why = Question.builder().id(12L).form(form).type(QuestionType.PARAGRAPH).label("Why?").required(true)
                .logicJson(new LogicEvaluator.LogicRule(11L, LogicEvaluator.Operator.EQUALS, "yes"))
                .build();
        form.setQuestions(List.of(name, likes, why));
    }

    @Test
    @DisplayName("DRAFT forms reject submissions")
    void draftFormRejected() {
        form.setStatus(FormStatus.DRAFT);
        assertThrows(FormNotAcceptingResponsesException.class,
                () -> service.validate(form, Map.of(10L, "Asha")));
    }

    @Test
    @DisplayName("A question id from another form is rejected, not silently defaulted to visible")
    void foreignQuestionIdRejected() {
        InvalidSubmissionException ex = assertThrows(InvalidSubmissionException.class,
                () -> service.validate(form, Map.of(10L, "Asha", 999L, "smuggled")));
        assertTrue(ex.getErrors().containsKey("999"), ex.getErrors().toString());
    }

    @Test
    @DisplayName("A visible required question must be answered")
    void missingRequiredRejected() {
        InvalidSubmissionException ex = assertThrows(InvalidSubmissionException.class,
                () -> service.validate(form, Map.of(11L, "no")));
        assertEquals(Map.of("10", "This question is required"), ex.getErrors());
    }

    @Test
    @DisplayName("Blank counts as unanswered for a required question")
    void blankRequiredRejected() {
        assertThrows(InvalidSubmissionException.class, () -> service.validate(form, Map.of(10L, "   ")));
    }

    @Test
    @DisplayName("A required question hidden by logic is not required")
    void hiddenRequiredQuestionNotEnforced() {
        var result = service.validate(form, Map.of(10L, "Asha", 11L, "no"));
        assertEquals(Map.of(10L, "Asha", 11L, "no"), result.effectiveAnswers());
        assertFalse(result.visibility().get(12L));
    }

    @Test
    @DisplayName("A required question revealed by logic is enforced")
    void revealedRequiredQuestionEnforced() {
        InvalidSubmissionException ex = assertThrows(InvalidSubmissionException.class,
                () -> service.validate(form, Map.of(10L, "Asha", 11L, "yes")));
        assertTrue(ex.getErrors().containsKey("12"));
    }

    @Test
    @DisplayName("Answers to hidden questions are dropped")
    void hiddenAnswersDropped() {
        var result = service.validate(form, Map.of(10L, "Asha", 11L, "no", 12L, "ghost"));
        assertFalse(result.effectiveAnswers().containsKey(12L));
    }

    @Test
    @DisplayName("Answers over the length limit are rejected")
    void overLongAnswerRejected() {
        String tooLong = "x".repeat(FormSubmissionService.MAX_ANSWER_LENGTH + 1);
        InvalidSubmissionException ex = assertThrows(InvalidSubmissionException.class,
                () -> service.validate(form, Map.of(10L, tooLong)));
        assertTrue(ex.getErrors().containsKey("10"));
    }

    @Test
    @DisplayName("A null answer value is treated as unanswered, not a crash")
    void nullValueTreatedAsUnanswered() {
        Map<Long, String> answers = new HashMap<>();
        answers.put(10L, "Asha");
        answers.put(11L, null);
        assertEquals(Map.of(10L, "Asha"), service.validate(form, answers).effectiveAnswers());
    }
}
