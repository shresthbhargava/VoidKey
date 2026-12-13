package com.voidkey.backend.form;

import com.voidkey.backend.form.dto.FormResponse;
import com.voidkey.backend.form.dto.FormSubmissionResponse;
import com.voidkey.backend.form.dto.SubmitFormRequest;
import com.voidkey.backend.search.AnswerDocument;
import com.voidkey.backend.search.AnswerSearchRepository;
import com.voidkey.backend.user.User;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/forms")
public class FormSubmissionController {

    private final FormService formService;
    private final FormSubmissionService formSubmissionService;
    private final AnswerSearchRepository answerSearchRepository;
    private final SubmittedResponseRepository responseRepository;

    public FormSubmissionController(FormService formService,
                                    FormSubmissionService formSubmissionService,
                                    AnswerSearchRepository answerSearchRepository,
                                    SubmittedResponseRepository responseRepository) {
        this.formService = formService;
        this.formSubmissionService = formSubmissionService;
        this.answerSearchRepository = answerSearchRepository;
        this.responseRepository = responseRepository;
    }

    // Public endpoint — no auth required. Returns form definition with questions
    // so the public submission page can render the form without a JWT.
    @GetMapping("/{formId}/public")
    public FormResponse getPublicForm(@PathVariable Long formId) {
        Form form = formService.getFormWithQuestionsPublic(formId);
        return FormResponse.from(form);
    }

    @PostMapping("/{formId}/submit")
    public ResponseEntity<FormSubmissionResponse> submitForm(
            @PathVariable Long formId,
            @Valid @RequestBody SubmitFormRequest request) {

        Form form = formService.getFormWithQuestionsPublic(formId);
        Map<Long, Boolean> visibilityMap = formSubmissionService.evaluateVisibility(form, request.answers());

        Map<Long, String> effectiveAnswers = request.answers().entrySet().stream()
                .filter(entry -> visibilityMap.getOrDefault(entry.getKey(), true))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        formSubmissionService.saveSubmission(form, effectiveAnswers);

        FormSubmissionResponse response = new FormSubmissionResponse(formId, effectiveAnswers, visibilityMap);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{formId}/responses")
    public ResponseEntity<Object> getResponses(
            @PathVariable Long formId,
            @AuthenticationPrincipal User currentUser) {

        Form form = formService.getFormOwnedBy(formId, currentUser);

        // K-anonymity gate: on ANONYMOUS forms, the owner can't see any individual
        // response until enough responses exist that no single reporter is
        // identifiable just by being "the only one". This protects an early,
        // identifiable reporter even from the form owner themselves.
        if (form.getAnonymityMode() == FormAnonymityMode.ANONYMOUS) {
            long currentCount = responseRepository.countByFormId(formId);
            if (currentCount < form.getMinResponsesToReveal()) {
                Map<String, Object> locked = new HashMap<>();
                locked.put("locked", true);
                locked.put("currentCount", currentCount);
                locked.put("required", form.getMinResponsesToReveal());
                return ResponseEntity.ok(locked);
            }
        }

        List<SubmittedResponse> responses = responseRepository.findByFormIdWithAnswers(formId);
        List<Map<String, Object>> result = responses.stream().map(r -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", r.getId());
            map.put("submittedAt", r.getSubmittedAt());
            Map<Long, String> answersMap = r.getAnswers().stream()
                    .collect(Collectors.toMap(a -> a.getQuestion().getId(), Answer::getValue, (v1, v2) -> v1));
            map.put("answers", answersMap);
            return map;
        }).toList();

        return ResponseEntity.ok(result);
    }

    @GetMapping("/{formId}/responses/search")
    public List<AnswerDocument> searchResponses(
            @PathVariable Long formId,
            @RequestParam("q") String query,
            @AuthenticationPrincipal User currentUser) {

        formService.getFormOwnedBy(formId, currentUser);
        return answerSearchRepository.findByFormIdAndValueContaining(formId, query);
    }
}
