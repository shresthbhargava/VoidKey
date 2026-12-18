package com.voidkey.backend.form;

import com.voidkey.backend.form.dto.CreateFormRequest;
import com.voidkey.backend.form.dto.FormResponse;
import com.voidkey.backend.form.dto.FormSummaryResponse;
import com.voidkey.backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/forms")
@RequiredArgsConstructor
public class FormController {

    private final FormService formService;
    private final SubmittedResponseRepository responseRepository;

    @PatchMapping("/{id}/publish")
    public ResponseEntity<FormSummaryResponse> publish(@AuthenticationPrincipal User user, @PathVariable Long id) {
        Form form = formService.publishForm(id, user);
        return ResponseEntity.ok(FormSummaryResponse.from(form));
    }
    @PostMapping
    public ResponseEntity<FormSummaryResponse> create(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody CreateFormRequest request
    ) {
        Form form = formService.createForm(user, request.title(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(FormSummaryResponse.from(form));
    }

    @GetMapping
    public List<FormSummaryResponse> listMine(@AuthenticationPrincipal User user) {
        List<Form> forms = formService.getFormsForOwner(user);
        if (forms.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : responseRepository.countByFormIds(forms.stream().map(Form::getId).toList())) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return forms.stream()
                .map(form -> FormSummaryResponse.from(form, counts.getOrDefault(form.getId(), 0L)))
                .toList();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal User user, @PathVariable Long id) {
        formService.deleteForm(id, user);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}")
    public FormResponse getOne(@AuthenticationPrincipal User user, @PathVariable Long id) {
        Form form = formService.getFormWithQuestions(id, user);
        return FormResponse.from(form);
    }
}