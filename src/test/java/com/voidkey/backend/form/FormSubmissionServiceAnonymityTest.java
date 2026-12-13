package com.voidkey.backend.form;

import com.voidkey.backend.agent.core.AgentService;
import com.voidkey.backend.search.AnswerSearchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FormSubmissionServiceAnonymityTest {

    private QuestionRepository questionRepository;
    private SubmittedResponseRepository responseRepository;
    private AnswerSearchRepository answerSearchRepository;
    private AgentService agentService;
    private FormSubmissionService service;

    @BeforeEach
    void setUp() {
        questionRepository = mock(QuestionRepository.class);
        responseRepository = mock(SubmittedResponseRepository.class);
        answerSearchRepository = mock(AnswerSearchRepository.class);
        agentService = mock(AgentService.class);

        service = new FormSubmissionService(
                questionRepository, responseRepository, answerSearchRepository, agentService);

        // save() just returns whatever entity it was given, with answers untouched —
        // enough for these tests, which only inspect the object passed TO save(),
        // not what a real DB would assign (no ids needed here).
        when(responseRepository.save(any(SubmittedResponse.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("ANONYMOUS form: stored submittedAt is truncated to day precision, not the exact instant")
    void anonymousFormTruncatesTimestampToDay() {
        Form form = Form.builder()
                .id(1L)
                .anonymityMode(FormAnonymityMode.ANONYMOUS)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        SubmittedResponse saved = service.saveSubmission(form, Map.of());

        Instant expectedFloor = Instant.now().truncatedTo(ChronoUnit.DAYS);
        assertEquals(expectedFloor, saved.getSubmittedAt(),
                "ANONYMOUS form's submittedAt must be exactly day-truncated, not merely close to it");
    }

    @Test
    @DisplayName("NONE form: submittedAt is left null here so JPA's @PrePersist assigns the real instant on save")
    void nonAnonymousFormLeavesTimestampForJpaToAssign() {
        Form form = Form.builder()
                .id(2L)
                .anonymityMode(FormAnonymityMode.NONE)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        SubmittedResponse saved = service.saveSubmission(form, Map.of());

        // We never called the builder's submittedAt(...) for non-anonymous forms —
        // the entity's own @PrePersist hook is what assigns Instant.now() at the
        // real Hibernate flush, which this mock-based test correctly does not simulate.
        assertNull(saved.getSubmittedAt(),
                "Non-anonymous forms must not have their timestamp pre-set by the service — that's JPA's job");
    }

    @Test
    @DisplayName("Agent fires exactly when the response count reaches minResponsesToReveal, not before")
    void agentDoesNotFireBeforeThreshold() {
        Form form = Form.builder()
                .id(3L)
                .anonymityMode(FormAnonymityMode.ANONYMOUS)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        when(responseRepository.countByFormId(3L)).thenReturn(3L);

        service.saveSubmission(form, Map.of());

        verify(agentService, never()).analyzeForm(any());
    }

    @Test
    @DisplayName("Agent fires exactly when the response count reaches minResponsesToReveal")
    void agentFiresExactlyAtThreshold() {
        Form form = Form.builder()
                .id(4L)
                .anonymityMode(FormAnonymityMode.ANONYMOUS)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        when(responseRepository.countByFormId(4L)).thenReturn(5L);

        service.saveSubmission(form, Map.of());

        ArgumentCaptor<Long> formIdCaptor = ArgumentCaptor.forClass(Long.class);
        verify(agentService, times(1)).analyzeForm(formIdCaptor.capture());
        assertEquals(4L, formIdCaptor.getValue());
    }

    @Test
    @DisplayName("Agent does not re-fire on every submission after threshold has already passed")
    void agentDoesNotRefireAfterThresholdAlreadyPassed() {
        Form form = Form.builder()
                .id(5L)
                .anonymityMode(FormAnonymityMode.ANONYMOUS)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        when(responseRepository.countByFormId(5L)).thenReturn(9L);

        service.saveSubmission(form, Map.of());

        verify(agentService, never()).analyzeForm(any());
    }

    @Test
    @DisplayName("NONE form never triggers the agent from saveSubmission, regardless of response count")
    void nonAnonymousFormNeverTriggersAgentFromSubmission() {
        Form form = Form.builder()
                .id(6L)
                .anonymityMode(FormAnonymityMode.NONE)
                .minResponsesToReveal(5)
                .build();
        form.setQuestions(java.util.List.of());

        service.saveSubmission(form, Map.of());

        verify(responseRepository, never()).countByFormId(any());
        verify(agentService, never()).analyzeForm(any());
    }
}
