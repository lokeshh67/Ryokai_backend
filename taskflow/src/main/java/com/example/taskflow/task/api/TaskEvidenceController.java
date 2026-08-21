package com.example.taskflow.task.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

import com.example.taskflow.user.domain.User;
import com.example.taskflow.task.api.response.TaskEvidenceDTO;
import com.example.taskflow.task.api.request.TaskEvidenceRequestDTO;
import com.example.taskflow.task.api.response.ImageUploadResponseDTO;
import com.example.taskflow.task.application.command.TaskEvidenceService;
import com.example.taskflow.user.application.UserService;
import com.example.taskflow.integration.storage.FileStorageService;
import com.example.taskflow.integration.storage.StoredFile;

@RestController
@RequestMapping(value = "/api/v1/tasks", produces = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
@Validated
public class TaskEvidenceController {

    private final TaskEvidenceService taskEvidenceService;
    private final UserService userService;
    private final FileStorageService fileStorageService;

    public TaskEvidenceController(
            TaskEvidenceService taskEvidenceService,
            UserService userService,
            FileStorageService fileStorageService) {
        this.taskEvidenceService = taskEvidenceService;
        this.userService = userService;
        this.fileStorageService = fileStorageService;
    }

    // Helper to get currently logged-in user securely
    private User getCurrentUser(UserDetails userDetails) {
        if (userDetails == null) {
            throw new RuntimeException("Unauthorized: No authenticated user found");
        }
        return userService.getCurrentUser(userDetails.getUsername());
    }

    @GetMapping("/{taskId}/evidence")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_VIEW')")
    public ResponseEntity<List<TaskEvidenceDTO>> listEvidence(@PathVariable @Min(1) Long taskId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(taskEvidenceService.listEvidence(taskId, getCurrentUser(userDetails)));
    }

    @PostMapping("/{taskId}/evidence")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_UPDATE')")
    public ResponseEntity<TaskEvidenceDTO> addEvidence(@PathVariable @Min(1) Long taskId,
            @Valid @RequestBody TaskEvidenceRequestDTO request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(taskEvidenceService.addEvidence(taskId, request, getCurrentUser(userDetails)));
    }

    @DeleteMapping("/{taskId}/evidence/{evidenceId}")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_UPDATE')")
    public ResponseEntity<Void> deleteEvidence(@PathVariable @Min(1) Long taskId,
            @PathVariable @Min(1) Long evidenceId,
            @AuthenticationPrincipal UserDetails userDetails) {
        taskEvidenceService.deleteEvidence(taskId, evidenceId, getCurrentUser(userDetails));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{taskId}/evidence/upload")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_UPDATE')")
    public ResponseEntity<ImageUploadResponseDTO> uploadEvidenceImage(
            @PathVariable @Min(1) Long taskId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserDetails userDetails) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        // NV-05: this endpoint is for image evidence only — reject anything that
        // isn't an explicitly whitelisted image content type / extension.
        String contentType = file.getContentType();
        String filename = file.getOriginalFilename();
        if (!isAllowedImage(contentType, filename)) {
            throw new IllegalArgumentException("Only image files (PNG, JPEG, GIF, WebP) are allowed for evidence uploads.");
        }
        StoredFile stored = fileStorageService.store("evidence/" + taskId, file);
        ImageUploadResponseDTO response = new ImageUploadResponseDTO(stored.key(), stored.originalFilename(), "SUCCESS");
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    private static final java.util.Set<String> ALLOWED_IMAGE_TYPES = java.util.Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp");
    private static final java.util.Set<String> ALLOWED_IMAGE_EXTS = java.util.Set.of(
            "png", "jpg", "jpeg", "gif", "webp");

    private boolean isAllowedImage(String contentType, String filename) {
        if (contentType != null && ALLOWED_IMAGE_TYPES.contains(contentType.toLowerCase())) {
            return true;
        }
        if (filename != null && filename.contains(".")) {
            String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
            return ALLOWED_IMAGE_EXTS.contains(ext);
        }
        return false;
    }
}