package com.example.taskflow.github.api;

import com.example.taskflow.github.application.TaskPullLinkService;
import com.example.taskflow.github.dto.TaskPullLinkDTO;
import com.example.taskflow.github.dto.TaskPullLinkRequest;
import com.example.taskflow.user.application.UserService;
import com.example.taskflow.user.domain.User;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Task &lt;-&gt; pull request links. Task authorization is delegated to the security layer. */
@RestController
@RequestMapping("/api/v1/github/tasks/{taskId}/pulls")
public class TaskPullLinkController {

    private final TaskPullLinkService linkService;
    private final UserService userService;

    public TaskPullLinkController(TaskPullLinkService linkService, UserService userService) {
        this.linkService = linkService;
        this.userService = userService;
    }

    private User currentUser(UserDetails userDetails) {
        return userService.getCurrentUser(userDetails.getUsername());
    }

    @GetMapping
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_VIEW')")
    public List<TaskPullLinkDTO> list(@PathVariable Long taskId) {
        return linkService.listForTask(taskId);
    }

    @PostMapping
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_UPDATE')")
    public ResponseEntity<TaskPullLinkDTO> link(
            @PathVariable Long taskId,
            @Valid @RequestBody TaskPullLinkRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(linkService.link(
                taskId, request.repoFullName(), request.prNumber(), currentUser(userDetails)));
    }

    @DeleteMapping("/{owner}/{repo}/{number}")
    @PreAuthorize("hasPermission(#taskId, 'Task', 'TASK_UPDATE')")
    public ResponseEntity<Void> unlink(
            @PathVariable Long taskId,
            @PathVariable String owner,
            @PathVariable String repo,
            @PathVariable int number) {
        linkService.unlink(taskId, owner + "/" + repo, number);
        return ResponseEntity.noContent().build();
    }
}
