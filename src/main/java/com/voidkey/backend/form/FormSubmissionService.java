package com.voidkey.backend.form;

import com.voidkey.backend.agent.core.AgentService;
import com.voidkey.backend.logic.LogicEvaluator;
import com.voidkey.backend.search.AnswerDocument;
import com.voidkey.backend.search.AnswersSavedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FormSubmissionService {

    public static final int MAX_ANSWER_LENGTH = 5000;

    private final SubmittedResponseRepository responseRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final AgentService agentService;

    public FormSubmissionService(SubmittedResponseRepository responseRepository,
                                 ApplicationEventPublisher eventPublisher,
                                 AgentService agentService) {
        this.responseRepository = responseRepository;
        this.eventPublisher = eventPublisher;
        this.agentService = agentService;
    }

    public record ValidatedSubmission(Map<Long, String> effectiveAnswers, Map<Long, Boolean> visibility) {}

    /**
     * Checks a public submission against the form before anything is stored.
     * The endpoint is unauthenticated, so nothing in the request is trusted:
     *  - only PUBLISHED forms accept responses;
     *  - every key must be a question of THIS form (ids are global sequences, so a
     *    question id from another form would otherwise be accepted);
     *  - answers are length-capped;
     *  - a choice question's answer must be one of its options (checkboxes: one or more,
     *    one per line), so a crafted request can't store an option that doesn't exist;
     *  - every visible required question must be answered. A required question hidden
     *    by conditional logic is not required, since the respondent never saw it.
     * Blank answers count as unanswered.
     */
    public ValidatedSubmission validate(Form form, Map<Long, String> submitted) {
        if (form.getStatus() != FormStatus.PUBLISHED) {
            throw new FormNotAcceptingResponsesException(form.getId());
        }

        Map<Long, Question> questionsById = questionsById(form);
        Map<String, String> errors = new LinkedHashMap<>();
        Map<Long, String> answers = new HashMap<>();

        if (submitted.size() > questionsById.size()) {
            throw new InvalidSubmissionException(Map.of("answers",
                    "Form has " + questionsById.size() + " questions but " + submitted.size() + " answers were sent"));
        }

        for (Map.Entry<Long, String> entry : submitted.entrySet()) {
            Long questionId = entry.getKey();
            String value = entry.getValue();
            if (questionId == null || !questionsById.containsKey(questionId)) {
                errors.put(String.valueOf(questionId), "Not a question on this form");
            } else if (value != null && value.length() > MAX_ANSWER_LENGTH) {
                errors.put(questionId.toString(), "Answer exceeds " + MAX_ANSWER_LENGTH + " characters");
            } else if (value != null && !value.isBlank()) {
                Question question = questionsById.get(questionId);
                if (QuestionOptions.isChoice(question.getType())) {
                    String normalized = QuestionOptions.normalizeAnswer(question, value);
                    if (normalized == null) {
                        errors.put(questionId.toString(), "Pick one of the listed options");
                        continue;
                    }
                    value = normalized;
                }
                answers.put(questionId, value);
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidSubmissionException(errors);
        }

        Map<Long, Boolean> visibility = evaluateVisibility(form, answers);

        for (Question question : form.getQuestions()) {
            boolean visible = Boolean.TRUE.equals(visibility.get(question.getId()));
            if (visible && question.isRequired() && !answers.containsKey(question.getId())) {
                errors.put(question.getId().toString(), "This question is required");
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidSubmissionException(errors);
        }

        // Answers to questions hidden by logic are dropped ("ghost answers").
        Map<Long, String> effective = answers.entrySet().stream()
                .filter(e -> Boolean.TRUE.equals(visibility.get(e.getKey())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        return new ValidatedSubmission(effective, visibility);
    }

    public Map<Long, Boolean> evaluateVisibility(Form form, Map<Long, String> submittedAnswers) {
        Map<Long, Boolean> visibilityMap = new HashMap<>();
        Map<Long, String> effectiveAnswers = new HashMap<>(submittedAnswers);

        for (Question question : form.getQuestions()) {
            LogicEvaluator.LogicNode logic = question.getLogicJson();

            boolean isVisible = (logic == null) || LogicEvaluator.evaluateNode(logic, effectiveAnswers);
            visibilityMap.put(question.getId(), isVisible);

            if (!isVisible) {
                effectiveAnswers.remove(question.getId());
            }
        }

        return visibilityMap;
    }

    // Anonymous forms round submittedAt to day-precision. An exact timestamp
    // ("the only report submitted at 2:47am") can single out a respondent in
    // a low-volume form even with no other identifying data stored.
    private Instant anonymizedTimestamp() {
        return Instant.now().truncatedTo(ChronoUnit.DAYS);
    }

    @Transactional
    public SubmittedResponse saveSubmission(Form form, Map<Long, String> effectiveAnswers) {
        SubmittedResponse.SubmittedResponseBuilder responseBuilder = SubmittedResponse.builder()
                .form(form);

        boolean isAnonymous = form.getAnonymityMode() == FormAnonymityMode.ANONYMOUS;
        if (isAnonymous) {
            responseBuilder.submittedAt(anonymizedTimestamp());
        }

        SubmittedResponse response = responseBuilder.build();

        // Questions come from the form itself, never a global findById: an answer can
        // only ever attach to a question of the form being submitted.
        Map<Long, Question> questionsById = questionsById(form);
        for (Map.Entry<Long, String> entry : effectiveAnswers.entrySet()) {
            Question question = questionsById.get(entry.getKey());
            if (question == null) {
                throw new QuestionNotFoundException(entry.getKey());
            }

            Answer answer = Answer.builder()
                    .response(response)
                    .question(question)
                    .value(entry.getValue())
                    .build();

            response.getAnswers().add(answer);
        }

        SubmittedResponse saved = responseRepository.save(response);

        // Not written to Elasticsearch here. The event is delivered by AnswerIndexer only
        // after this transaction commits, so an indexing failure can't roll back the
        // Postgres save and a rolled-back save is never indexed.
        List<AnswerDocument> documents = saved.getAnswers().stream()
                .map(answer -> new AnswerDocument(
                        String.valueOf(answer.getId()),
                        form.getId(),
                        answer.getQuestion().getId(),
                        answer.getQuestion().getLabel(),
                        answer.getValue()))
                .toList();
        eventPublisher.publishEvent(new AnswersSavedEvent(form.getId(), documents));

        // On ANONYMOUS forms, the moment the reveal threshold is crossed, run the
        // agent immediately so spam/duplicate flags are already sitting there by
        // the time the owner unlocks responses — the data arrives pre-vetted.
        if (isAnonymous) {
            long currentCount = responseRepository.countByFormId(form.getId());
            if (currentCount == form.getMinResponsesToReveal()) {
                agentService.analyzeForm(form.getId());
            }
        }

        return saved;
    }

    private static Map<Long, Question> questionsById(Form form) {
        return form.getQuestions().stream()
                .collect(Collectors.toMap(Question::getId, Function.identity(), (a, b) -> a));
    }
}
