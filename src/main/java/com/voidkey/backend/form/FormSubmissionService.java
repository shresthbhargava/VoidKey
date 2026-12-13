package com.voidkey.backend.form;

import com.voidkey.backend.agent.core.AgentService;
import com.voidkey.backend.logic.LogicEvaluator;
import com.voidkey.backend.search.AnswerDocument;
import com.voidkey.backend.search.AnswerSearchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

@Service
public class FormSubmissionService {

    private final QuestionRepository questionRepository;
    private final SubmittedResponseRepository responseRepository;
    private final AnswerSearchRepository answerSearchRepository;
    private final AgentService agentService;

    public FormSubmissionService(QuestionRepository questionRepository,
                                 SubmittedResponseRepository responseRepository,
                                 AnswerSearchRepository answerSearchRepository,
                                 AgentService agentService) {
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.answerSearchRepository = answerSearchRepository;
        this.agentService = agentService;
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

        for (Map.Entry<Long, String> entry : effectiveAnswers.entrySet()) {
            Question question = questionRepository.findById(entry.getKey())
                    .orElseThrow(() -> new QuestionNotFoundException(entry.getKey()));

            Answer answer = Answer.builder()
                    .response(response)
                    .question(question)
                    .value(entry.getValue())
                    .build();

            response.getAnswers().add(answer);
        }

        SubmittedResponse saved = responseRepository.save(response);

        // Index into Elasticsearch AFTER the Postgres save, so each Answer has a
        // real generated id. Indexing failure here shouldn't roll back the DB save —
        // search is a secondary concern, not the source of truth.
        for (Answer answer : saved.getAnswers()) {
            AnswerDocument doc = new AnswerDocument(
                    answer.getId().toString(),
                    form.getId(),
                    answer.getQuestion().getId(),
                    answer.getQuestion().getLabel(),
                    answer.getValue()
            );
            answerSearchRepository.save(doc);
        }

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
}
