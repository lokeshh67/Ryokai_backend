package com.example.ryokai.task.api;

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

import com.example.ryokai.user.domain.User;
import com.example.ryokai.task.api.response.TaskEvidenceDTO;
import com.example.ryokai.task.api.request.TaskEvidenceRequestDTO;
import com.example.ryokai.task.api.response.ImageUploadResponseDTO;
import com.example.ryokai.task.application.command.TaskEvidenceService;
import com.example.ryokai.user.application.UserService;
import com.example.ryokai.integration.storage.FileStorageService;
import com.example.ryokai.integration.storage.LoadedFile;
import com.example.ryokai.integration.storage.StoredFile;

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
    public ResponseEntity<ImageUploadResponseDTO> uploadEvidenceFile(
            @PathVariable @Min(1) Long taskId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserDetails userDetails) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        // General attachments: images, PDF, documents, spreadsheets, slides,
        // plain text/data files and zip archives. Anything else is rejected.
        String contentType = file.getContentType();
        String filename = file.getOriginalFilename();
        if (!isAllowedFile(contentType, filename)) {
            throw new IllegalArgumentException("Only image, PDF, document, text or archive files are allowed for evidence uploads.");
        }
        StoredFile stored = fileStorageService.store("evidence/" + taskId, file);
        ImageUploadResponseDTO response = new ImageUploadResponseDTO(stored.key(), stored.originalFilename(), "SUCCESS");
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Streams a stored evidence file back. Authenticated via the usual Bearer
     * token and permission-checked on the parent task, so stored keys are never
     * publicly addressable.
     */
    @GetMapping("/{taskId}/evidence/{evidenceId}/file")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_VIEW')")
    public ResponseEntity<byte[]> downloadEvidenceFile(
            @PathVariable @Min(1) Long taskId,
            @PathVariable @Min(1) Long evidenceId,
            @AuthenticationPrincipal UserDetails userDetails) {
        getCurrentUser(userDetails);
        var evidence = taskEvidenceService.getEvidenceForTask(taskId, evidenceId);
        if (evidence.getImageKey() == null || evidence.getImageKey().isBlank()) {
            throw new IllegalArgumentException("This evidence has no attached file");
        }
        LoadedFile loaded = fileStorageService.load(evidence.getImageKey());

        // Inline only for formats the browser renders safely; SVG is forced to
        // download because it can embed scripts.
        boolean safeInline = (loaded.contentType().startsWith("image/") && !"image/svg+xml".equals(loaded.contentType()))
                || "application/pdf".equals(loaded.contentType());
        String disposition = (safeInline ? "inline" : "attachment") + "; filename=\"" + sanitizeFilename(loaded.filename()) + "\"";

        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, disposition)
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType(loaded.contentType()))
                .body(loaded.bytes());
    }

    private static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) return "evidence-file";
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static final java.util.Set<String> ALLOWED_FILE_TYPES = java.util.Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp", "image/svg+xml",
            "application/pdf",
            "text/plain", "text/markdown", "text/csv", "application/json",
            "application/zip",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");
    private static final java.util.Set<String> ALLOWED_FILE_EXTS = java.util.Set.of(
            "png", "jpg", "jpeg", "gif", "webp", "svg",
            "pdf", "txt", "md", "csv", "json", "zip",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx");

    private boolean isAllowedFile(String contentType, String filename) {
        if (contentType != null && ALLOWED_FILE_TYPES.contains(contentType.toLowerCase())) {
            return true;
        }
        if (filename != null && filename.contains(".")) {
            String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
            return ALLOWED_FILE_EXTS.contains(ext);
        }
        return false;
    }
}