package com.voidkey.backend.storage;

import com.voidkey.backend.form.*;
import com.voidkey.backend.user.User;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.Map;

@RestController
@RequestMapping("/api/forms")
public class FileUploadController {

    private final FileStorageService fileStorageService;
    private final FormService formService;
    private final QuestionRepository questionRepository;

    public FileUploadController(FileStorageService fileStorageService,
                                FormService formService,
                                QuestionRepository questionRepository) {
        this.fileStorageService = fileStorageService;
        this.formService = formService;
        this.questionRepository = questionRepository;
    }

    // Public — respondents submitting to a public form aren't authenticated.
    @PostMapping("/{formId}/questions/{questionId}/upload")
    public ResponseEntity<Map<String, String>> uploadFile(
            @PathVariable Long formId,
            @PathVariable Long questionId,
            @RequestParam("file") MultipartFile file) {

        Question question = questionRepository.findByIdAndFormId(questionId, formId)
                .orElseThrow(() -> new QuestionNotFoundException(questionId));

        if (question.getType() != QuestionType.FILE_UPLOAD) {
            return ResponseEntity.badRequest().build();
        }

        Form form = formService.getFormWithQuestionsPublic(formId);
        boolean stripMetadata = form.getAnonymityMode() == FormAnonymityMode.ANONYMOUS;

        String fileKey = fileStorageService.store(formId, file, stripMetadata);
        return ResponseEntity.ok(Map.of("fileKey", fileKey));
    }

    // Owner-only — this is what actually protects an uploaded evidence file from
    // being viewable by anyone who guesses or obtains the link.
    @GetMapping("/{formId}/files/{fileKey}")
    public ResponseEntity<Resource> downloadFile(
            @PathVariable Long formId,
            @PathVariable String fileKey,
            @AuthenticationPrincipal User currentUser) {

        formService.getFormOwnedBy(formId, currentUser);

        Path filePath = fileStorageService.resolve(formId, fileKey);
        Resource resource = new FileSystemResource(filePath);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", "attachment; filename=\"" + fileKey + "\"")
                .body(resource);
    }
}
