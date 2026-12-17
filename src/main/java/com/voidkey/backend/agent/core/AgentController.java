package com.voidkey.backend.agent.core;

import com.voidkey.backend.form.FormService;
import com.voidkey.backend.user.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/forms/{formId}/agent")
public class AgentController {

    private final AgentService agentService;
    private final FormService formService;

    public AgentController(AgentService agentService, FormService formService) {
        this.agentService = agentService;
        this.formService = formService;
    }

    // Owner-only: analyzing responses is part of managing the form, same trust
    // boundary as viewing responses themselves.
    @PostMapping("/analyze")
    public List<AgentDecisionEntity> analyze(@PathVariable Long formId, @AuthenticationPrincipal User user) {
        formService.getFormOwnedBy(formId, user); // enforces ownership; throws if not owner
        return agentService.analyzeForm(formId);
    }

    // Owner-only: the suggestions still waiting for review, so the review tab can show
    // them as soon as it opens instead of only after a new check.
    @GetMapping("/decisions")
    public List<AgentDecisionEntity> pending(@PathVariable Long formId, @AuthenticationPrincipal User user) {
        formService.getFormOwnedBy(formId, user);
        return agentService.pendingDecisions(formId);
    }

    @PatchMapping("/decisions/{decisionId}/feedback")
    public ResponseEntity<Void> feedback(
            @PathVariable Long formId,
            @PathVariable Long decisionId,
            @AuthenticationPrincipal User user,
            @Valid @RequestBody FeedbackRequest body) {

        formService.getFormOwnedBy(formId, user);
        // formId is passed down so the service only resolves a decision that belongs to
        // this (owned) form: owning form A must not let you give feedback on form B's decisions.
        agentService.recordFeedback(formId, decisionId, body.accepted());
        return ResponseEntity.noContent().build();
    }

    // Boolean, not boolean, so a missing field is a 400 instead of silently meaning "rejected".
    public record FeedbackRequest(@NotNull(message = "accepted is required") Boolean accepted) {}
}